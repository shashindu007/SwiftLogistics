package lk.swiftlogistics.order.steps;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lk.swiftlogistics.order.IntegrationTest;
import lk.swiftlogistics.order.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@IntegrationTest
class SagaControllerTest {

    private static final Duration LIMIT = Duration.ofSeconds(30);
    private static final String SAGAS = "/api/v1/sagas";
    private static final String RETRY_QUEUE = "test.saga-retry-requested";
    private static final Instant MORNING = Instant.parse("2027-01-04T08:00:00Z");

    @Autowired
    MockMvcTester mvc;
    @Autowired
    TestUsers users;
    @Autowired
    OrderSteps steps;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    RabbitTemplate rabbit;
    @Autowired
    AmqpAdmin rabbitAdmin;

    private Cookie operator;
    private UUID order;

    /** The other test classes also save steps, and the list shows the steps of all orders. */
    @BeforeEach
    void startWithoutProblems() {
        jdbc.sql("DELETE FROM order_step").update();
        rabbitAdmin.purgeQueue(RETRY_QUEUE, false);
        operator = users.operator();
        order = newOrder();
    }

    // ---- who can use it

    @Test
    void onlyAnOperatorCanUseIt() {
        for (Cookie user : List.of(users.newClient(), users.newDriver())) {
            assertThat(mvc.get().uri(SAGAS).cookie(user)).hasStatus(HttpStatus.FORBIDDEN);
            assertThat(mvc.get().uri(SAGAS + "/" + order).cookie(user)).hasStatus(HttpStatus.FORBIDDEN);
            assertThat(retry(user, order)).hasStatus(HttpStatus.FORBIDDEN);
        }
        assertThat(mvc.get().uri(SAGAS)).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    /** The tests run without demo mode, as in real work. */
    @Test
    void withoutDemoModeEvenAnOperatorFindsNoSwitches() {
        assertThat(mvc.get().uri("/api/v1/demo/switches").cookie(operator)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(mvc.put().uri("/api/v1/demo/switches/WMS/DOWN").cookie(operator)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(mvc.post().uri("/api/v1/demo/routes/" + order + "/load").cookie(operator))
                .hasStatus(HttpStatus.NOT_FOUND);
        assertThat(mvc.get().uri("/api/v1/demo/switches").cookie(users.newClient())).hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void anUnknownOrderGives404() {
        assertThat(mvc.get().uri(SAGAS + "/" + UUID.randomUUID()).cookie(operator)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(retry(operator, UUID.randomUUID())).hasStatus(HttpStatus.NOT_FOUND);
    }

    // ---- the list

    @Test
    void theOldestProblemComesFirstAndTheListHasPages() {
        UUID second = newOrder();
        UUID third = newOrder();
        problem(third, 3, StepStatus.WAITING, 1, MORNING.plusSeconds(20));
        problem(order, 3, StepStatus.NEEDS_ATTENTION, 10, MORNING);
        problem(second, 3, StepStatus.UNDO_WAITING, 1, MORNING.plusSeconds(10));

        String firstPage = get("?size=2");
        String secondPage = get("?size=2&page=1");

        assertThat(JsonPath.<List<String>>read(firstPage, "$.items[*].orderId"))
                .containsExactly(order.toString(), second.toString());
        assertThat(JsonPath.<List<String>>read(secondPage, "$.items[*].orderId")).containsExactly(third.toString());
        assertThat(JsonPath.<Integer>read(secondPage, "$.total")).isEqualTo(3);
        Map<String, Object> first = JsonPath.read(firstPage, "$.items[0]");
        assertThat(first).containsEntry("step", "WMS").containsEntry("status", "NEEDS_ATTENTION")
                .containsEntry("attempts", 10).containsEntry("error", "ConnectException")
                .containsEntry("problemSince", "2027-01-04T08:00:00Z").containsKey("orderNumber");
    }

    @Test
    void theListCanShowOneKindOfProblem() {
        problem(order, 3, StepStatus.NEEDS_ATTENTION, 10, MORNING);
        problem(newOrder(), 3, StepStatus.WAITING, 1, MORNING);

        String page = get("?status=NEEDS_ATTENTION");

        assertThat(JsonPath.<List<String>>read(page, "$.items[*].orderId")).containsExactly(order.toString());
        assertThat(JsonPath.<Integer>read(page, "$.total")).isEqualTo(1);
        for (String wrong : List.of("status=DONE", "status=BROKEN", "size=51", "page=-1")) {
            assertThat(mvc.get().uri(SAGAS + "?" + wrong).cookie(operator)).as(wrong).hasStatus(HttpStatus.BAD_REQUEST);
        }
    }

    // ---- one order

    @Test
    void aProblemKeepsItsFirstTimeAndIsGoneWhenTheStepWorks() {
        problem(order, 3, StepStatus.WAITING, 1, MORNING);
        problem(order, 4, StepStatus.WAITING, 2, MORNING.plusSeconds(5));
        assertThat(firstStep()).containsEntry("attempts", 2).containsEntry("problemSince", "2027-01-04T08:00:00Z");

        steps.save(new StepChange(order, 5, MORNING.plusSeconds(9), "WMS", StepStatus.DONE, "PKG-1", null, null));

        assertThat(firstStep()).containsEntry("status", "DONE").containsEntry("reference", "PKG-1")
                .containsEntry("attempts", 2).doesNotContainKeys("error", "problemSince");
        assertThat(JsonPath.<Integer>read(get(""), "$.total")).isZero();

        problem(order, 6, StepStatus.UNDO_WAITING, 1, MORNING.plusSeconds(60));
        assertThat(firstStep()).as("the operator still sees the package").containsEntry("reference", "PKG-1")
                .containsEntry("attempts", 1).containsEntry("problemSince", "2027-01-04T08:01:00Z");
    }

    @Test
    void theStepsAreInTheOrderOfTheWork() {
        for (String step : List.of("ROS", "WMS", "CMS")) {
            steps.save(new StepChange(order, 3, MORNING, step, StepStatus.RUNNING, null, null, null));
        }

        assertThat(JsonPath.<List<String>>read(get("/" + order), "$.steps[*].step"))
                .containsExactly("CMS", "WMS", "ROS");
    }

    // ---- restart

    @Test
    void twoClicksSendOneEventAndSaveTheOperator() throws IOException {
        problem(order, 9, StepStatus.NEEDS_ATTENTION, 10, MORNING);

        assertThat(retry(operator, order)).hasStatus(HttpStatus.ACCEPTED);
        assertThat(retry(operator, order)).hasStatus(HttpStatus.ACCEPTED);

        waitUntilAllEventsAreSent();
        String event = nextRetryEvent();
        assertThat(problemsWithTheContract(event)).isEmpty();
        assertThat(JsonPath.<String>read(event, "$.orderId")).isEqualTo(order.toString());
        assertThat(JsonPath.<Integer>read(event, "$.sequence")).isEqualTo(9);
        assertThat(nextRetryEvent()).as("the second click sends nothing").isNull();
        assertThat(JsonPath.<List<String>>read(get("/" + order), "$.restarts[*].operator")).containsExactly("Operator");
    }

    @Test
    void whenTheProblemComesBackTheOrderCanBeRestartedAgain() {
        problem(order, 9, StepStatus.NEEDS_ATTENTION, 10, MORNING);
        retry(operator, order);
        problem(order, 15, StepStatus.NEEDS_ATTENTION, 10, MORNING.plusSeconds(600));

        assertThat(retry(operator, order)).hasStatus(HttpStatus.ACCEPTED);

        assertThat(JsonPath.<List<String>>read(get("/" + order), "$.restarts[*].operator")).hasSize(2);
    }

    @Test
    void anOrderThatOnlyWaitsCannotBeRestarted() {
        assertThat(retry(operator, order)).as("no step yet").hasStatus(HttpStatus.CONFLICT);
        problem(order, 3, StepStatus.WAITING, 1, MORNING);
        assertThat(retry(operator, order)).hasStatus(HttpStatus.CONFLICT);

        assertThat(JsonPath.<List<String>>read(get("/" + order), "$.restarts")).isEmpty();
    }

    // ---- helpers

    private UUID newOrder() {
        MvcTestResult answer = mvc.post().uri("/api/v1/orders").cookie(users.newClient())
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"product": "Tea set", "quantity": 2, "weightGrams": 1200,
                         "recipientName": "Nimal Perera", "address": "12 Galle Road, Colombo 03",
                         "latitude": 6.9101, "longitude": 79.8508, "priority": "NORMAL"}
                        """).exchange();
        return UUID.fromString(JsonPath.read(bodyOf(answer), "$.id"));
    }

    private void problem(UUID orderId, int sequence, StepStatus status, int attempt, Instant time) {
        steps.save(new StepChange(orderId, sequence, time, "WMS", status, null, attempt, "ConnectException"));
    }

    private MvcTestResult retry(Cookie user, UUID orderId) {
        return mvc.post().uri(SAGAS + "/" + orderId + "/retry").cookie(user).exchange();
    }

    private String get(String rest) {
        MvcTestResult answer = mvc.get().uri(SAGAS + rest).cookie(operator).exchange();
        assertThat(answer).hasStatusOk();
        return bodyOf(answer);
    }

    private Map<String, Object> firstStep() {
        return JsonPath.read(get("/" + order), "$.steps[0]");
    }

    private void waitUntilAllEventsAreSent() {
        await().atMost(LIMIT).until(() -> jdbc.sql("SELECT count(*) FROM outbox WHERE sent_at IS NULL")
                .query(Long.class).single() == 0);
    }

    private String nextRetryEvent() {
        Message message = rabbit.receive(RETRY_QUEUE, 500);
        return message == null ? null : new String(message.getBody(), StandardCharsets.UTF_8);
    }

    private List<com.networknt.schema.Error> problemsWithTheContract(String event) throws IOException {
        String contract = Files.readString(Path.of("../contracts/events/saga.retry.requested.v1.schema.json"));
        Schema schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(contract);
        return schema.validate(event, InputFormat.JSON);
    }

    private String bodyOf(MvcTestResult result) {
        return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }
}
