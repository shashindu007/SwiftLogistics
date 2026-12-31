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
import java.util.UUID;
import lk.swiftlogistics.order.IntegrationTest;
import lk.swiftlogistics.order.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** The test plays integration-service: it sends the events that match the contracts. */
@IntegrationTest
class OrderProgressTest {

    private static final Duration LIMIT = Duration.ofSeconds(30);

    @Autowired
    MockMvcTester mvc;
    @Autowired
    TestUsers users;
    @Autowired
    RabbitTemplate rabbit;
    @Autowired
    AmqpAdmin rabbitAdmin;
    @Autowired
    JdbcClient jdbc;

    private Cookie client;
    private String orderId;
    private String orderNumber;

    @BeforeEach
    void submitAnOrder() {
        rabbitAdmin.purgeQueue(IntegrationEventQueue.DEAD_NAME, false);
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
        assertThat(deadLetter(100)).isNull();
    }

    // ---- errors

    @ParameterizedTest
    @ValueSource(strings = {"this is not JSON", "null", "{}"})
    void aBrokenEventGoesToTheDeadLetterQueueAndTheNextOneWorks(String broken) throws IOException {
        sendRaw("order.confirmed", broken);
        send("order.confirmed", 8, REFERENCES);

        waitForStatus("CONFIRMED");
        assertThat(deadLetter(LIMIT.toMillis())).isEqualTo(broken);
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

        sendRaw("package.status.changed", unknownStatus);
        assertThat(deadLetter(LIMIT.toMillis())).isEqualTo(unknownStatus);
        sendRaw("order.confirmed", noReferences);
        assertThat(deadLetter(LIMIT.toMillis())).isEqualTo(noReferences);
        sendRaw("order.rejected", noReason);
        assertThat(deadLetter(LIMIT.toMillis())).isEqualTo(noReason);
        sendRaw("package.status.changed", unknownOrder);
        assertThat(deadLetter(LIMIT.toMillis())).isEqualTo(unknownOrder);
    }

    // ---- helpers

    private static final String REFERENCES =
            "\"references\": {\"CMS\": \"CMS-1\", \"WMS\": \"PKG-1\", \"ROS\": \"STOP-1\"}";

    private String send(String type, int sequence, String data) throws IOException {
        String event = """
                {"eventId": "%s", "type": "%s", "version": 1, "occurredAt": "2027-01-04T08:00:00Z",
                 "orderId": "%s", "sequence": %d, "data": {"orderNumber": "%s", %s}}
                """.formatted(UUID.randomUUID(), type, orderId, sequence, orderNumber, data);
        String contract = Files.readString(Path.of("../contracts/events/" + type + ".v1.schema.json"));
        Schema schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(contract);
        assertThat(schema.validate(event, InputFormat.JSON)).as("the test sends real events").isEmpty();
        sendRaw(type, event);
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

    private String references() {
        return jdbc.sql("""
                        SELECT concat_ws(' ', cms_reference, wms_reference, ros_reference)
                        FROM client_order WHERE id = :id
                        """)
                .param("id", UUID.fromString(orderId)).query(String.class).single();
    }

    private String deadLetter(long waitMillis) {
        Message message = rabbit.receive(IntegrationEventQueue.DEAD_NAME, waitMillis);
        return message == null ? null : new String(message.getBody(), StandardCharsets.UTF_8);
    }

    private String bodyOf(MvcTestResult result) {
        return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }
}
