package lk.swiftlogistics.integration.saga;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import lk.swiftlogistics.integration.IntegrationTest;
import lk.swiftlogistics.integration.SimulatorProcess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

@IntegrationTest
class SagaRunnerTest {

    private static final Duration LIMIT = Duration.ofSeconds(60);
    private static final AtomicInteger LAST_NUMBER = new AtomicInteger(30_000);

    record Step(String step, String status, int attempts, String reference) {
    }

    @Autowired
    Sagas sagas;
    @Autowired
    SagaRepository repository;
    @Autowired
    SagaRunner runner;
    @Autowired
    List<SagaStep> steps;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    TransactionTemplate transaction;
    @Autowired
    SimulatorProcess simulator;

    /** After this, the connection to the WMS is open, and no step needs a second attempt. */
    @BeforeEach
    void waitUntilOneOrderWorks() {
        DeliveryOrder order = newOrder();
        sagas.start(order);
        waitUntilConfirmed(order);
    }

    @Test
    void anOrderReachesAllThreeSystems() {
        DeliveryOrder order = newOrder();

        sagas.start(order);

        waitUntilConfirmed(order);
        assertThat(stepsOf(order)).extracting(Step::step).containsExactly("CMS", "ROS", "WMS");
        assertThat(stepsOf(order)).allMatch(step -> step.status().equals("DONE") && step.attempts() == 1);
        assertThat(stepsOf(order).stream().map(Step::reference).toList().toString())
                .matches("\\[CMS-\\d+, STOP-\\d+, PKG-\\d+]");
    }

    @Test
    void everyChangeSendsAnEventThatMatchesItsContract() throws IOException {
        DeliveryOrder order = newOrder();

        sagas.start(order);

        waitUntilConfirmed(order);
        List<String> events = eventsOf(order);
        assertThat(events).hasSize(7).extracting(event -> JsonPath.<Integer>read(event, "$.sequence"))
                .doesNotHaveDuplicates();
        assertThat(events.subList(0, 6)).extracting(event ->
                        JsonPath.read(event, "$.data.step") + " " + JsonPath.read(event, "$.data.status"))
                .containsExactly("CMS RUNNING", "CMS DONE", "WMS RUNNING", "WMS DONE", "ROS RUNNING", "ROS DONE");
        assertThat(JsonPath.<String>read(events.getLast(), "$.type")).isEqualTo("order.confirmed");
        for (String event : events) {
            assertThat(problemsWithTheContract(event)).isEmpty();
        }
        await().atMost(LIMIT).until(() -> unsentEventsOf(order) == 0);
    }

    // ---- crashes and failures

    /** We play the copy that crashes: the CMS step is saved, but the answer of the WMS is lost. */
    @Test
    void afterACrashTheSagaContinuesAndNoSystemGetsTheOrderTwice() {
        DeliveryOrder order = newOrder();
        transaction.executeWithoutResult(status -> {
            repository.insert(order);
            nextAttempt(order, "now() + interval '1 hour'");
        });
        String cmsReference = steps.get(0).execute(order);
        sagas.stepStarts(order, "CMS");
        sagas.stepIsDone(order, "CMS", cmsReference);
        sagas.stepStarts(order, "WMS");
        String lostPackage = steps.get(1).execute(order);

        nextAttempt(order, "now()");

        waitUntilConfirmed(order);
        assertThat(stepsOf(order)).contains(
                new Step("CMS", "DONE", 1, cmsReference),
                new Step("WMS", "DONE", 2, lostPackage));
        assertThat(eventsOf(order)).hasSize(7);
    }

    @Test
    void anOrderWaitsWhileTheOtherSystemsAreDown() {
        DeliveryOrder order = newOrder();
        simulator.stop();
        try {
            sagas.start(order);

            await().atMost(LIMIT).until(() -> stepsOf(order).stream().anyMatch(step -> step.attempts() > 1));
            assertThat(statusOf(order)).isEqualTo("RUNNING");
            assertThat(jdbc.sql("SELECT last_error FROM saga_step WHERE order_id = :id").param("id", order.orderId())
                    .query(String.class).single()).isNotBlank();
        } finally {
            simulator.start();
        }

        waitUntilConfirmed(order);
        assertThat(eventsOf(order)).hasSize(7);
    }

    /** The number of attempts and the time of the next one are in the database, so a restart does not forget them. */
    @Test
    void afterEachFailedAttemptTheNextOneComesLater() {
        DeliveryOrder order = newOrder();
        transaction.executeWithoutResult(status -> {
            repository.insert(order);
            nextAttempt(order, "now() + interval '1 hour'");
        });

        for (int seconds : List.of(2, 4, 8, 16)) {
            sagas.stepStarts(order, "CMS");
            assertThat(secondsUntilTheNextAttempt(order)).as("reservation").isBetween(25.0, 30.0);
            sagas.stepFailed(order, "CMS", "ConnectException");
            assertThat(secondsUntilTheNextAttempt(order)).isBetween(seconds - 1.0, seconds * 1.2);
        }

        nextAttempt(order, "now()");
        waitUntilConfirmed(order);
        assertThat(stepsOf(order)).extracting(Step::attempts).containsExactly(5, 1, 1);
    }

    // ---- refused orders

    @Test
    void aRefusedOrderIsNotTriedAgain() throws IOException {
        DeliveryOrder london = newOrder(51.5);

        sagas.start(london);

        await().atMost(LIMIT).until(() -> statusOf(london).equals("UNDOING"));
        assertThat(rejectReasonOf(london)).isEqualTo("The address is outside the delivery area");
        assertThat(stepsOf(london)).filteredOn(step -> step.step().equals("ROS"))
                .containsExactly(new Step("ROS", "REFUSED", 1, null));
        assertThat(problemsWithTheContract(eventsOf(london).getLast())).isEmpty();
        assertThat(JsonPath.<String>read(eventsOf(london).getLast(), "$.data.status")).isEqualTo("REFUSED");
    }

    // ---- more than one copy of the service

    @Test
    void manyRunnersAtTheSameMomentRunEachStepOnce() {
        List<DeliveryOrder> orders = Stream.generate(this::newOrder).limit(30).toList();
        transaction.executeWithoutResult(status -> orders.forEach(repository::insert));

        try (ExecutorService threads = Executors.newFixedThreadPool(4)) {
            for (int i = 0; i < 4; i++) {
                threads.submit(runner::runDueSagas);
            }
        }

        for (DeliveryOrder order : orders) {
            waitUntilConfirmed(order);
            assertThat(stepsOf(order)).hasSize(3).allMatch(step -> step.attempts() == 1);
            assertThat(eventsOf(order)).hasSize(7);
        }
    }

    // ---- helpers

    private DeliveryOrder newOrder() {
        return newOrder(6.9101);
    }

    private DeliveryOrder newOrder(double latitude) {
        return new DeliveryOrder(UUID.randomUUID(), "ORD-" + LAST_NUMBER.incrementAndGet(), UUID.randomUUID(),
                "Tea set", 2, 1200, "Nimal Perera", "12 Galle Road, Colombo 03", latitude, 79.8508);
    }

    private void waitUntilConfirmed(DeliveryOrder order) {
        await().atMost(LIMIT).until(() -> statusOf(order).equals("CONFIRMED"));
    }

    private String statusOf(DeliveryOrder order) {
        return jdbc.sql("SELECT status FROM saga WHERE order_id = :id").param("id", order.orderId())
                .query(String.class).single();
    }

    private String rejectReasonOf(DeliveryOrder order) {
        return jdbc.sql("SELECT reject_reason FROM saga WHERE order_id = :id").param("id", order.orderId())
                .query(String.class).single();
    }

    private List<Step> stepsOf(DeliveryOrder order) {
        return jdbc.sql("SELECT step, status, attempts, reference FROM saga_step WHERE order_id = :id ORDER BY step")
                .param("id", order.orderId()).query(Step.class).list();
    }

    /** Without the events of the warehouse, because they can come at any time. WmsEventsTest tests them. */
    private List<String> eventsOf(DeliveryOrder order) {
        return jdbc.sql("""
                        SELECT payload FROM outbox WHERE order_id = :id AND type <> 'package.status.changed'
                        ORDER BY (payload::json ->> 'sequence')::int
                        """)
                .param("id", order.orderId()).query(String.class).list();
    }

    private long unsentEventsOf(DeliveryOrder order) {
        return jdbc.sql("SELECT count(*) FROM outbox WHERE order_id = :id AND sent_at IS NULL")
                .param("id", order.orderId()).query(Long.class).single();
    }

    private double secondsUntilTheNextAttempt(DeliveryOrder order) {
        return jdbc.sql("SELECT extract(epoch FROM next_attempt_at - clock_timestamp()) FROM saga WHERE order_id = :id")
                .param("id", order.orderId()).query(Double.class).single();
    }

    private void nextAttempt(DeliveryOrder order, String time) {
        jdbc.sql("UPDATE saga SET next_attempt_at = " + time + " WHERE order_id = :id")
                .param("id", order.orderId()).update();
    }

    private List<com.networknt.schema.Error> problemsWithTheContract(String event) throws IOException {
        String type = JsonPath.read(event, "$.type");
        String contract = Files.readString(Path.of("../contracts/events/" + type + ".v1.schema.json"));
        Schema schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(contract);
        return schema.validate(event, InputFormat.JSON);
    }
}
