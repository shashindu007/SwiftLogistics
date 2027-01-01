package lk.swiftlogistics.order.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import lk.swiftlogistics.order.IntegrationTest;
import lk.swiftlogistics.order.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.rabbitmq.RabbitMQContainer;

@IntegrationTest
class OutboxTest {

    private static final Duration LIMIT = Duration.ofSeconds(30);

    @Autowired
    MockMvcTester mvc;
    @Autowired
    TestUsers users;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    TransactionTemplate transaction;
    @Autowired
    Outbox outbox;
    @Autowired
    OutboxPublisher publisher;
    @Autowired
    RabbitTemplate rabbit;
    @Autowired
    AmqpAdmin rabbitAdmin;
    @Autowired
    RabbitMQContainer rabbitMq;
    @Autowired
    Queue testQueue;
    @Autowired
    Binding testBinding;

    /** The other test classes also submit orders, so their events must be gone first. */
    @BeforeEach
    void startWithAnEmptyQueue() {
        waitUntilAllEventsAreSent();
        rabbitAdmin.purgeQueue(testQueue.getName(), false);
    }

    // ---- saved together

    @Test
    void anOrderSendsOneEventThatMatchesTheContract() throws Exception {
        String order = bodyOf(submit(users.newClient(), newKey(), "Tea set"));
        waitUntilAllEventsAreSent();

        List<String> events = readQueue();

        assertThat(events).hasSize(1);
        assertThat(problemsWithTheContract(events.getFirst())).isEmpty();
        Map<String, Object> event = JsonPath.read(events.getFirst(), "$");
        Map<String, Object> data = JsonPath.read(events.getFirst(), "$.data");
        assertThat(event).containsEntry("type", "order.received")
                .containsEntry("orderId", JsonPath.read(order, "$.id"));
        assertThat(data).containsEntry("orderNumber", JsonPath.read(order, "$.orderNumber"))
                .containsEntry("product", "Tea set").containsEntry("weightGrams", 1200)
                .doesNotContainKey("note");
    }

    @Test
    void theSameRequestTwiceSendsOneEvent() throws Exception {
        Cookie client = users.newClient();
        String key = newKey();

        submit(client, key, "Tea set");
        submit(client, key, "Tea set");
        waitUntilAllEventsAreSent();

        assertThat(readQueue()).hasSize(1);
    }

    @Test
    void whenTheEventCannotBeSavedTheOrderIsNotSavedToo() {
        long ordersBefore = count("SELECT count(*) FROM client_order");
        Cookie client = users.newClient();
        jdbc.sql("ALTER TABLE outbox ADD CONSTRAINT refuse_all CHECK (type = 'nothing') NOT VALID").update();
        try {
            assertThat(submit(client, newKey(), "Tea set")).hasStatus(HttpStatus.BAD_REQUEST);
        } finally {
            jdbc.sql("ALTER TABLE outbox DROP CONSTRAINT refuse_all").update();
        }

        assertThat(count("SELECT count(*) FROM client_order")).isEqualTo(ordersBefore);
    }

    @Test
    void whenTheOrderCannotBeSavedThereIsNoEvent() {
        long eventsBefore = count("SELECT count(*) FROM outbox");

        // PostgreSQL cannot save a zero character.
        assertThat(submit(users.newClient(), newKey(), "Tea set\", \"note\": \"\\u0000")).hasStatus(HttpStatus.BAD_REQUEST);

        assertThat(count("SELECT count(*) FROM outbox")).isEqualTo(eventsBefore);
    }

    @Test
    void anEventWithoutATransactionIsRefused() {
        assertThatThrownBy(() -> outbox.add("order.received", UUID.randomUUID(), 1, Map.of()))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    // ---- RabbitMQ has a problem

    @Test
    void ordersAreAcceptedWhileRabbitMqIsDownAndTheirEventsAreSentLater() throws Exception {
        Cookie client = users.newClient();
        rabbitMqControl("stop_app");
        try {
            for (int i = 0; i < 5; i++) {
                assertThat(submit(client, newKey(), "Tea set")).hasStatus(HttpStatus.ACCEPTED);
            }
            publisher.publish();

            assertThat(unsentEvents()).isEqualTo(5);
            assertThat(mvc.get().uri("/actuator/health/readiness")).hasStatusOk();
        } finally {
            rabbitMqControl("start_app");
        }
        waitUntilAllEventsAreSent();

        assertThat(differentEvents(readQueue())).isEqualTo(5);
    }

    @Test
    void anEventThatReachesNoQueueIsNotMarkedAsSent() throws Exception {
        rabbitAdmin.removeBinding(testBinding);
        try {
            submit(users.newClient(), newKey(), "Tea set");
            publisher.publish();

            assertThat(unsentEvents()).isEqualTo(1);
        } finally {
            rabbitAdmin.declareBinding(testBinding);
        }
        waitUntilAllEventsAreSent();

        assertThat(readQueue()).hasSize(1);
    }

    // ---- more than one copy of the service

    @Test
    void manyPublishersAtTheSameMomentSendEachEventOnce() throws Exception {
        UUID orderId = UUID.fromString(JsonPath.read(bodyOf(submit(users.newClient(), newKey(), "Tea set")), "$.id"));
        waitUntilAllEventsAreSent();
        rabbitAdmin.purgeQueue(testQueue.getName(), false);
        transaction.executeWithoutResult(status -> {
            for (int i = 0; i < 200; i++) {
                outbox.add("order.received", orderId, 1, Map.of());
            }
        });

        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> publishers = new ArrayList<>();
        try (ExecutorService threads = Executors.newFixedThreadPool(4)) {
            for (int i = 0; i < 4; i++) {
                publishers.add(threads.submit(() -> {
                    start.await();
                    publisher.publish();
                    return null;
                }));
            }
            start.countDown();
        }
        for (Future<?> each : publishers) {
            each.get();
        }
        waitUntilAllEventsAreSent();

        List<String> events = readQueue();
        assertThat(events).hasSize(200);
        assertThat(differentEvents(events)).isEqualTo(200);
    }

    // ---- helpers

    private void waitUntilAllEventsAreSent() {
        await().atMost(LIMIT).until(() -> unsentEvents() == 0);
    }

    private long unsentEvents() {
        return count("SELECT count(*) FROM outbox WHERE sent_at IS NULL");
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    private List<String> readQueue() {
        List<String> events = new ArrayList<>();
        Message message = rabbit.receive(testQueue.getName());
        while (message != null) {
            events.add(new String(message.getBody(), StandardCharsets.UTF_8));
            message = rabbit.receive(testQueue.getName());
        }
        return events;
    }

    private long differentEvents(List<String> events) {
        return events.stream().map(event -> JsonPath.<String>read(event, "$.eventId")).distinct().count();
    }

    private List<Error> problemsWithTheContract(String event) throws Exception {
        String contract = Files.readString(Path.of("../contracts/events/order.received.v1.schema.json"));
        Schema schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(contract);
        return schema.validate(event, InputFormat.JSON);
    }

    /** Stops only RabbitMQ inside the container. A restart of the container would change its port. */
    private void rabbitMqControl(String command) throws Exception {
        assertThat(rabbitMq.execInContainer("rabbitmqctl", command).getExitCode()).isZero();
    }

    private String newKey() {
        return UUID.randomUUID().toString();
    }

    private MvcTestResult submit(Cookie client, String key, String product) {
        return mvc.post().uri("/api/v1/orders").cookie(client).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"product": "%s", "quantity": 2, "weightGrams": 1200,
                         "recipientName": "Nimal Perera", "address": "12 Galle Road, Colombo 03",
                         "latitude": 6.9101, "longitude": 79.8508, "priority": "NORMAL"}
                        """.formatted(product)).exchange();
    }

    private String bodyOf(MvcTestResult result) {
        return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }
}
