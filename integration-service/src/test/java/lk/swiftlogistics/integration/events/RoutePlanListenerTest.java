package lk.swiftlogistics.integration.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lk.swiftlogistics.integration.IntegrationTest;
import lk.swiftlogistics.integration.SimulatorProcess;
import lk.swiftlogistics.integration.saga.DeliveryOrder;
import lk.swiftlogistics.integration.saga.SagaStep;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The test plays order-service: it asks for routes and reads the answer. */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class RoutePlanListenerTest {

    private static final Duration LIMIT = Duration.ofSeconds(60);
    private static final AtomicInteger LAST_NUMBER = new AtomicInteger(80_000);
    private static final String VAN = UUID.randomUUID().toString();

    @Autowired
    RabbitTemplate rabbit;
    @Autowired
    AmqpAdmin rabbitAdmin;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    List<SagaStep> systems;
    @Autowired
    SimulatorProcess simulator;

    @BeforeEach
    void startWithAnEmptyDeadLetterQueue() {
        rabbitAdmin.purgeQueue(QueueConfig.ROUTE_PLAN_DEAD_QUEUE, false);
    }

    @AfterEach
    void repairTheRos() {
        simulator.turn("ROS", "NORMAL");
    }

    @Test
    void theRosPlansTheRoutes() throws IOException {
        String near = newStop(1_000, 6.93);
        String far = newStop(1_000, 7.20);
        String heavy = newStop(9_000, 6.94);

        String answer = answerTo(send(vehicles(1), far, heavy, near));

        assertThat(problemsWithTheContract(answer)).isEmpty();
        assertThat(type(answer)).isEqualTo("route.planned");
        assertThat(list(answer, "routes[*].vehicleId")).containsExactly(VAN);
        assertThat(list(answer, "routes[0].stopIds")).as("the nearest stop comes first").containsExactly(near, far);
        assertThat(JsonPath.<Integer>read(answer, "$.data.routes[0].distanceMeters")).isGreaterThan(20_000);
        assertThat(list(answer, "notPlanned")).containsExactly(heavy);
        assertThat(list(answer, "unknownStops")).isEmpty();
    }

    /** The ROS answers 404 to the whole question when it does not know one of the stops. */
    @Test
    void unknownStopsDoNotStopTheOthers() throws IOException {
        String known = newStop(1_000, 6.93);

        String answer = answerTo(send(vehicles(1), "STOP-1", known, "STOP-2"));

        assertThat(problemsWithTheContract(answer)).isEmpty();
        assertThat(list(answer, "routes[0].stopIds")).containsExactly(known);
        assertThat(list(answer, "unknownStops")).containsExactly("STOP-1", "STOP-2");
    }

    @Test
    void aPlanWithOnlyUnknownStopsHasNoRoutes() throws IOException {
        String answer = answerTo(send(vehicles(1), "STOP-1", "STOP-2"));

        assertThat(problemsWithTheContract(answer)).isEmpty();
        assertThat(list(answer, "routes")).isEmpty();
        assertThat(list(answer, "unknownStops")).containsExactly("STOP-1", "STOP-2");
    }

    @Test
    void aPlanWaitsWhileTheRosIsDown(CapturedOutput log) throws IOException {
        String stop = newStop(1_000, 6.93);
        simulator.turn("ROS", "DOWN");

        String planId = send(vehicles(1), stop);
        await().atMost(LIMIT).until(() -> log.getOut().contains("The ROS did not plan " + planId));
        assertThat(answers(planId)).isEmpty();
        simulator.turn("ROS", "NORMAL");

        assertThat(list(answerTo(planId), "routes[0].stopIds")).containsExactly(stop);
        assertThat(deadLetter(100)).isNull();
    }

    /** The contract allows 100 vehicles. */
    @Test
    void aPlanThatTheRosRefusesHasFailed() throws IOException {
        String answer = answerTo(send(vehicles(101), newStop(1_000, 6.93)));

        assertThat(problemsWithTheContract(answer)).isEmpty();
        assertThat(type(answer)).isEqualTo("route.plan.failed");
    }

    @Test
    void aBrokenEventGoesToTheDeadLetterQueue() {
        String planId = send("", "STOP-1");

        assertThat(deadLetter(LIMIT.toMillis())).contains(planId);
        assertThat(answers(planId)).isEmpty();
    }

    // ---- helpers

    private String newStop(int weightGrams, double latitude) {
        SagaStep ros = systems.stream().filter(each -> each.name().equals("ROS")).findFirst().orElseThrow();
        return ros.execute(new DeliveryOrder(UUID.randomUUID(), "ORD-" + LAST_NUMBER.incrementAndGet(),
                UUID.randomUUID(), "Tea set", 1, weightGrams, "Nimal Perera", "12 Galle Road", latitude, 79.87));
    }

    private String vehicles(int count) {
        return IntStream.range(0, count)
                .mapToObj(i -> "{\"id\": \"%s\", \"maxWeightGrams\": 5000}".formatted(i == 0 ? VAN : UUID.randomUUID()))
                .collect(Collectors.joining(", "));
    }

    private String send(String vehicles, String... stopIds) {
        String planId = UUID.randomUUID().toString();
        String event = """
                {"eventId": "%s", "type": "route.plan.requested", "version": 1, "occurredAt": "2027-01-04T08:00:00Z",
                 "data": {"planId": "%s", "start": {"latitude": 6.9271, "longitude": 79.8612},
                          "vehicles": [%s], "stopIds": ["%s"]}}
                """.formatted(UUID.randomUUID(), planId, vehicles, String.join("\", \"", stopIds));
        rabbit.send(QueueConfig.EVENTS_EXCHANGE, QueueConfig.ROUTE_PLAN,
                MessageBuilder.withBody(event.getBytes(StandardCharsets.UTF_8)).build());
        return planId;
    }

    /** Waits until the answer is not only saved, but also sent. */
    private String answerTo(String planId) {
        await().atMost(LIMIT).until(() -> answers(planId).size() == 1);
        return answers(planId).getFirst();
    }

    private List<String> answers(String planId) {
        return jdbc.sql("SELECT payload FROM outbox WHERE payload LIKE :planId AND sent_at IS NOT NULL")
                .param("planId", "%" + planId + "%").query(String.class).list();
    }

    private String deadLetter(long waitMillis) {
        Message message = rabbit.receive(QueueConfig.ROUTE_PLAN_DEAD_QUEUE, waitMillis);
        return message == null ? null : new String(message.getBody(), StandardCharsets.UTF_8);
    }

    private String type(String answer) {
        return JsonPath.read(answer, "$.type");
    }

    private List<Object> list(String answer, String path) {
        return JsonPath.read(answer, "$.data." + path);
    }

    private List<com.networknt.schema.Error> problemsWithTheContract(String event) throws IOException {
        String contract = Files.readString(Path.of("../contracts/events/" + type(event) + ".v1.schema.json"));
        Schema schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(contract);
        return schema.validate(event, InputFormat.JSON);
    }
}
