package lk.swiftlogistics.integration.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import lk.swiftlogistics.integration.IntegrationTest;
import lk.swiftlogistics.integration.saga.DeliveryOrder;
import lk.swiftlogistics.integration.saga.Sagas;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The test plays order-service: it sends the event that matches the contract. */
@IntegrationTest
class SagaRetryListenerTest {

    private static final Duration LIMIT = Duration.ofSeconds(60);
    private static final AtomicInteger LAST_NUMBER = new AtomicInteger(50_000);

    @Autowired
    RabbitTemplate rabbit;
    @Autowired
    AmqpAdmin rabbitAdmin;
    @Autowired
    Sagas sagas;
    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void startWithAnEmptyDeadLetterQueue() {
        rabbitAdmin.purgeQueue(QueueConfig.SAGA_RETRY_DEAD_QUEUE, false);
    }

    @Test
    void theSameEventTwiceRestartsTheSagaOnce() throws IOException {
        DeliveryOrder order = orderThatNeedsAttention();
        String event = event(order);

        send(event);
        send(event);

        waitForStatus(order, "REJECTED");
        await().atMost(LIMIT).until(() -> waitingEvents() == 0);
        assertThat(statusOf(order)).isEqualTo("REJECTED");
        assertThat(deadLetter(100)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"this is not JSON", "null", "{}"})
    void aBrokenEventGoesToTheDeadLetterQueue(String broken) {
        send(broken);

        assertThat(deadLetter(LIMIT.toMillis())).isEqualTo(broken);
    }

    // ---- helpers

    /** All three systems have this order, and the saga is stuck on its way back. */
    private DeliveryOrder orderThatNeedsAttention() {
        DeliveryOrder order = new DeliveryOrder(UUID.randomUUID(), "ORD-" + LAST_NUMBER.incrementAndGet(),
                UUID.randomUUID(), "Tea set", 2, 1200, "Nimal Perera", "12 Galle Road, Colombo 03", 6.9101, 79.8508);
        sagas.start(order);
        waitForStatus(order, "CONFIRMED");
        jdbc.sql("UPDATE saga SET status = 'NEEDS_ATTENTION', reject_reason = 'test' WHERE order_id = :id")
                .param("id", order.orderId()).update();
        return order;
    }

    private String event(DeliveryOrder order) throws IOException {
        int sequence = jdbc.sql("SELECT last_sequence FROM saga WHERE order_id = :id").param("id", order.orderId())
                .query(Integer.class).single();
        String event = """
                {"eventId": "%s", "type": "saga.retry.requested", "version": 1, "occurredAt": "2027-01-04T08:00:00Z",
                 "orderId": "%s", "sequence": %d, "data": {"orderNumber": "%s"}}
                """.formatted(UUID.randomUUID(), order.orderId(), sequence, order.orderNumber());
        String contract = Files.readString(Path.of("../contracts/events/saga.retry.requested.v1.schema.json"));
        Schema schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(contract);
        assertThat(schema.validate(event, InputFormat.JSON)).as("the test sends real events").isEmpty();
        return event;
    }

    private void send(String event) {
        rabbit.send("swift.events", "saga.retry.requested",
                MessageBuilder.withBody(event.getBytes(StandardCharsets.UTF_8)).build());
    }

    private void waitForStatus(DeliveryOrder order, String status) {
        await().atMost(LIMIT).until(() -> statusOf(order).equals(status));
    }

    private String statusOf(DeliveryOrder order) {
        return jdbc.sql("SELECT status FROM saga WHERE order_id = :id").param("id", order.orderId())
                .query(String.class).single();
    }

    private long waitingEvents() {
        return rabbitAdmin.getQueueInfo(QueueConfig.SAGA_RETRY_QUEUE).getMessageCount();
    }

    private String deadLetter(long waitMillis) {
        Message message = rabbit.receive(QueueConfig.SAGA_RETRY_DEAD_QUEUE, waitMillis);
        return message == null ? null : new String(message.getBody(), StandardCharsets.UTF_8);
    }
}
