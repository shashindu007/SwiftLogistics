package lk.swiftlogistics.order.orders;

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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import lk.swiftlogistics.order.IntegrationTest;
import lk.swiftlogistics.order.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.util.StringUtils;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

/** The test plays integration-service: it sends the events that match the contracts. */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class OrderProgressTest {

    private static final Duration LIMIT = Duration.ofSeconds(30);
    private static final Duration DATABASE_DOWN = Duration.ofSeconds(15);

    @Autowired
    MockMvcTester mvc;
    @Autowired
    TestUsers users;
    @Autowired
    RabbitTemplate rabbit;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    PostgreSQLContainer postgres;
    @Autowired
    OrderProgress progress;
    @Autowired
    JsonMapper json;

    private Cookie client;
    private String orderId;
    private String orderNumber;

    @BeforeEach
    void submitAnOrder() {
        jdbc.sql("DELETE FROM dead_letter").update();
        client = users.newClient();
        String order = bodyOf(mvc.post().uri("/api/v1/orders").cookie(client)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"product": "Tea set", "quantity": 2, "weightGrams": 1200,
                         "recipientName": "Nimal Perera", "address": "12 Galle Road, Colombo 03",
                         "latitude": 6.9101, "longitude": 79.8508, "priority": "NORMAL"}
                        """).exchange());
        orderId = JsonPath.read(order, "$.id");
        orderNumber = JsonPath.read(order, "$.orderNumber");
    }

    @Test
    void theClientSeesEveryNewStatus() throws IOException {
        assertThat(status()).isEqualTo("RECEIVED");

        send("saga.step.changed", 2, "\"step\": \"CMS\", \"status\": \"RUNNING\"");
        waitForStatus("PROCESSING");
        send("order.confirmed", 8, REFERENCES);
        waitForStatus("CONFIRMED");
        send("package.status.changed", 9, "\"packageNumber\": \"PKG-1\", \"status\": \"READY\"");
        waitForStatus("READY");
        send("package.status.changed", 10, "\"packageNumber\": \"PKG-1\", \"status\": \"LOADED\"");
        waitForStatus("OUT_FOR_DELIVERY");

        assertThat(references()).isEqualTo("CMS-1 PKG-1 STOP-1");
    }

    @Test
    void anEventInTheWrongOrderNeverMovesAnOrderBack() throws IOException {
        send("package.status.changed", 7, "\"packageNumber\": \"PKG-1\", \"status\": \"READY\"");
        waitForEvents(1);
        send("order.confirmed", 9, REFERENCES);
        waitForEvents(2);
        send("saga.step.changed", 8, "\"step\": \"ROS\", \"status\": \"DONE\", \"reference\": \"STOP-1\"");
        waitForEvents(3);

        assertThat(status()).isEqualTo("READY");
        // The status stays, but nothing of the event is lost.
        assertThat(references()).isEqualTo("CMS-1 PKG-1 STOP-1");
    }

    @Test
    void theHistoryHasEveryStatusInTheRightOrder() throws IOException {
        send("package.status.changed", 9, "\"packageNumber\": \"PKG-1\", \"status\": \"READY\"");
        send("order.confirmed", 8, REFERENCES);
        send("saga.step.changed", 3, "\"step\": \"CMS\", \"status\": \"DONE\", \"reference\": \"CMS-1\"");
        send("saga.step.changed", 2, "\"step\": \"CMS\", \"status\": \"RUNNING\"");
        waitForEvents(4);

        String timeline = bodyOf(mvc.get().uri("/api/v1/orders/" + orderId + "/timeline").cookie(client).exchange());

        assertThat(JsonPath.<List<String>>read(timeline, "$[*].status"))
                .containsExactly("RECEIVED", "PROCESSING", "CONFIRMED", "READY");
        assertThat(JsonPath.<String>read(timeline, "$[0].at")).isEqualTo(JsonPath.read(order(), "$.createdAt"));
        assertThat(JsonPath.<String>read(timeline, "$[3].at")).isEqualTo("2027-01-04T08:00:00Z");
    }

    @Test
    void theClientSeesWhyAnOrderIsRejectedAndThisIsFinal() throws IOException {
        send("saga.step.changed", 2, "\"step\": \"ROS\", \"status\": \"REFUSED\"");
        waitForStatus("PROCESSING");
        assertThat(order()).doesNotContain("rejectionReason");

        send("order.rejected", 11, "\"reason\": \"The address is outside the delivery area\"");
        waitForStatus("REJECTED");
        send("package.status.changed", 7, "\"packageNumber\": \"PKG-1\", \"status\": \"READY\"");
        waitForEvents(3);

        assertThat(status()).isEqualTo("REJECTED");
        assertThat(JsonPath.<String>read(order(), "$.rejectionReason"))
                .isEqualTo("The address is outside the delivery area");
    }

    @Test
    void theSameEventTwiceIsSavedOnce() throws IOException {
        String event = send("saga.step.changed", 2, "\"step\": \"CMS\", \"status\": \"RUNNING\"");
        waitForEvents(1);
        String last = event.replace(JsonPath.read(event, "$.eventId"), UUID.randomUUID().toString());

        sendRaw("saga.step.changed", event, event, last);

        // The events are read one after the other. So when the last one is saved, the others are finished.
        waitForEvents(2);
        assertThat(deadLetters()).isZero();
    }

    /** Two copies of the service can handle two events of one order at the same moment. */
    @Test
    void tenEventsOfOneOrderAtTheSameMomentAreAllSaved() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> events = new ArrayList<>();
        try (ExecutorService threads = Executors.newFixedThreadPool(10)) {
            for (int sequence = 2; sequence < 12; sequence++) {
                String payload = event("saga.step.changed", sequence, "\"step\": \"CMS\", \"status\": \"RUNNING\"");
                events.add(threads.submit(() -> {
                    start.await();
                    progress.apply(json.readValue(payload, IntegrationEvent.class), payload);
                    return null;
                }));
            }
            start.countDown();
        }

        for (Future<?> event : events) {
            event.get();
        }
        assertThat(savedEvents()).isEqualTo(10);
        assertThat(status()).isEqualTo("PROCESSING");
        assertThat(savedStep()).as("the newest event wins").endsWith(" 11");
    }

    @Test
    void anOldStepEventDoesNotOverwriteANewerOne() throws IOException {
        send("saga.step.changed", 5, "\"step\": \"CMS\", \"status\": \"DONE\", \"reference\": \"CMS-1\"");
        send("saga.step.changed", 4,
                "\"step\": \"CMS\", \"status\": \"WAITING\", \"attempt\": 1, \"error\": \"ConnectException\"");
        waitForEvents(2);

        assertThat(savedStep()).isEqualTo("DONE 5");
    }

    @Test
    void theClientSeesNothingOfTheProblem() throws IOException {
        send("saga.step.changed", 4,
                "\"step\": \"CMS\", \"status\": \"NEEDS_ATTENTION\", \"attempt\": 10, \"error\": \"secret address\"");
        waitForEvents(1);

        assertThat(savedStep()).isEqualTo("NEEDS_ATTENTION 4");
        assertThat(status()).isEqualTo("PROCESSING");
        assertThat(order()).doesNotContain("secret address", "NEEDS_ATTENTION");
    }

    // ---- errors

    @ParameterizedTest
    @ValueSource(strings = {"this is not JSON", "null", "{}"})
    void aBrokenEventGoesToTheDeadLetterQueueAndTheNextOneWorks(String broken) throws IOException {
        sendRaw("order.confirmed", broken);
        send("order.confirmed", 8, REFERENCES);

        waitForStatus("CONFIRMED");
        waitForDeadLetter(broken);
    }

    @Test
    void anEventThatWeCannotUseGoesToTheDeadLetterQueue() throws IOException {
        String event = send("package.status.changed", 9, "\"packageNumber\": \"PKG-1\", \"status\": \"READY\"");
        waitForStatus("READY");
        String unknownStatus = event.replace("READY", "STOLEN");
        String noReferences = event.replace("package.status.changed", "order.confirmed");
        String noReason = event.replace("package.status.changed", "order.rejected");
        String unknownOrder = event.replace(orderId, UUID.randomUUID().toString())
                .replace(JsonPath.read(event, "$.eventId"), UUID.randomUUID().toString());

        String unknownStep = event.replace("package.status.changed", "saga.step.changed")
                .replace("\"packageNumber\"", "\"step\"").replace("PKG-1", "ABC");
        String unknownStepStatus = unknownStep.replace("ABC", "CMS");

        sendRaw("saga.step.changed", unknownStep);
        waitForDeadLetter(unknownStep);
        sendRaw("saga.step.changed", unknownStepStatus);
        waitForDeadLetter(unknownStepStatus);
        sendRaw("package.status.changed", unknownStatus);
        waitForDeadLetter(unknownStatus);
        sendRaw("order.confirmed", noReferences);
        waitForDeadLetter(noReferences);
        sendRaw("order.rejected", noReason);
        waitForDeadLetter(noReason);
        sendRaw("package.status.changed", unknownOrder);
        waitForDeadLetter(unknownOrder);
    }

    /** RabbitMQ counts every try, and after 20 tries it moves the event to the dead letter queue. */
    @Test
    void anEventWaitsWhileTheDatabaseIsDownAndCostsOnlyOneTry(CapturedOutput log) throws Exception {
        databaseControl("ALTER DATABASE test ALLOW_CONNECTIONS false");
        databaseControl("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = 'test'");
        try {
            send("saga.step.changed", 2, "\"step\": \"CMS\", \"status\": \"RUNNING\"");
            await().atMost(LIMIT).until(() -> failedTries(log) == 1);
            await().during(DATABASE_DOWN).atMost(LIMIT).until(() -> failedTries(log) == 1);
        } finally {
            databaseControl("ALTER DATABASE test ALLOW_CONNECTIONS true");
        }

        // Our own question can still get one of the closed connections, so it is asked again too.
        await().atMost(LIMIT).ignoreExceptionsInstanceOf(DataAccessException.class).until(() -> savedEvents() == 1);
        assertThat(status()).isEqualTo("PROCESSING");
        assertThat(deadLetters()).isZero();
    }

    // ---- helpers

    private static final String REFERENCES =
            "\"references\": {\"CMS\": \"CMS-1\", \"WMS\": \"PKG-1\", \"ROS\": \"STOP-1\"}";

    /** Works through another database, so it also works while the test database refuses every connection. */
    private void databaseControl(String sql) throws Exception {
        assertThat(postgres.execInContainer("psql", "-U", postgres.getUsername(), "-d", "postgres", "-c", sql)
                .getExitCode()).isZero();
    }

    private int failedTries(CapturedOutput log) {
        return StringUtils.countOccurrencesOf(log.getOut(), "for order " + orderId + " is tried again");
    }

    private String send(String type, int sequence, String data) throws IOException {
        String event = event(type, sequence, data);
        sendRaw(type, event);
        return event;
    }

    private String event(String type, int sequence, String data) throws IOException {
        String event = """
                {"eventId": "%s", "type": "%s", "version": 1, "occurredAt": "2027-01-04T08:00:00Z",
                 "orderId": "%s", "sequence": %d, "data": {"orderNumber": "%s", %s}}
                """.formatted(UUID.randomUUID(), type, orderId, sequence, orderNumber, data);
        String contract = Files.readString(Path.of("../contracts/events/" + type + ".v1.schema.json"));
        Schema schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(contract);
        assertThat(schema.validate(event, InputFormat.JSON)).as("the test sends real events").isEmpty();
        return event;
    }

    /** One channel for all events, because RabbitMQ keeps their order only inside one channel. */
    private void sendRaw(String type, String... events) {
        rabbit.invoke(channel -> {
            for (String event : events) {
                channel.send("swift.events", type,
                        MessageBuilder.withBody(event.getBytes(StandardCharsets.UTF_8)).build());
            }
            return null;
        });
    }

    private void waitForStatus(String expected) {
        await().atMost(LIMIT).until(() -> status().equals(expected));
    }

    private void waitForEvents(int count) {
        await().atMost(LIMIT).until(() -> savedEvents() == count);
    }

    private String order() {
        return bodyOf(mvc.get().uri("/api/v1/orders/" + orderId).cookie(client).exchange());
    }

    private String status() {
        return JsonPath.read(order(), "$.status");
    }

    private long savedEvents() {
        return jdbc.sql("SELECT count(*) FROM order_event WHERE order_id = :id").param("id", UUID.fromString(orderId))
                .query(Long.class).single();
    }

    /** The status and the event number of the CMS step. */
    private String savedStep() {
        return jdbc.sql("SELECT status || ' ' || sequence FROM order_step WHERE order_id = :id AND step = 'CMS'")
                .param("id", UUID.fromString(orderId)).query(String.class).single();
    }

    private String references() {
        return jdbc.sql("""
                        SELECT concat_ws(' ', cms_reference, wms_reference, ros_reference)
                        FROM client_order WHERE id = :id
                        """)
                .param("id", UUID.fromString(orderId)).query(String.class).single();
    }

    /** The service takes each message out of the dead letter queue and saves it in this table. */
    private void waitForDeadLetter(String content) {
        await().atMost(LIMIT).until(() -> jdbc.sql("SELECT count(*) FROM dead_letter WHERE content = :content")
                .param("content", content.getBytes(StandardCharsets.UTF_8)).query(Long.class).single() == 1);
    }

    private long deadLetters() {
        return jdbc.sql("SELECT count(*) FROM dead_letter").query(Long.class).single();
    }

    private String bodyOf(MvcTestResult result) {
        return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }
}
