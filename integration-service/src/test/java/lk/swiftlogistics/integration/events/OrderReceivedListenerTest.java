package lk.swiftlogistics.integration.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import lk.swiftlogistics.integration.IntegrationTest;
import lk.swiftlogistics.integration.saga.Sagas;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.util.StringUtils;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class OrderReceivedListenerTest {

    private static final Duration LIMIT = Duration.ofSeconds(30);
    private static final Duration DATABASE_DOWN = Duration.ofSeconds(15);
    private static final AtomicInteger LAST_NUMBER = new AtomicInteger(1000);

    @Autowired
    RabbitTemplate rabbit;
    @Autowired
    AmqpAdmin rabbitAdmin;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;
    @Autowired
    Sagas sagas;
    @Autowired
    PostgreSQLContainer postgres;

    @BeforeEach
    void startWithEmptyQueues() {
        rabbitAdmin.purgeQueue(QueueConfig.ORDER_RECEIVED_QUEUE, false);
        rabbitAdmin.purgeQueue(QueueConfig.ORDER_RECEIVED_DEAD_QUEUE, false);
    }

    @Test
    void anOrderGetsASaga() {
        String order = newOrder();

        send(event(UUID.randomUUID(), order));

        waitForSaga(order);
        assertThat(jdbc.sql("SELECT product, weight_grams, latitude FROM saga WHERE order_number = :order")
                .param("order", order).query().singleRow())
                .containsEntry("product", "Tea set")
                .containsEntry("weight_grams", 1200).containsEntry("latitude", 6.9101);
    }

    // ---- the same event again

    @Test
    void theSameEventTwiceCreatesOneSaga() {
        String order = newOrder();
        String event = event(UUID.randomUUID(), order);
        String last = newOrder();

        send(event, event, event(UUID.randomUUID(), last));

        // The events are read one after the other. So when the last one is saved, the others are finished.
        waitForSaga(last);
        assertThat(sagasOf(order)).isEqualTo(1);
        assertThat(deadLetter(100)).isNull();
    }

    /** Repeated, because the copies meet at the critical moment only sometimes. */
    @RepeatedTest(20)
    void theSameOrderTenTimesAtTheSameMomentCreatesOneSaga() throws Exception {
        String order = newOrder();
        OrderReceived event = json.readValue(event(UUID.randomUUID(), order), OrderReceived.class);

        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> copies = new ArrayList<>();
        try (ExecutorService threads = Executors.newFixedThreadPool(10)) {
            for (int i = 0; i < 10; i++) {
                copies.add(threads.submit(() -> {
                    start.await();
                    sagas.start(event.toOrder());
                    return null;
                }));
            }
            start.countDown();
        }

        for (Future<?> copy : copies) {
            copy.get();
        }
        assertThat(sagasOf(order)).isEqualTo(1);
    }

    // ---- errors

    @ParameterizedTest
    @ValueSource(strings = {"this is not JSON", "null", "{}", "{\"orderId\": \"1\"}"})
    void aBrokenEventGoesToTheDeadLetterQueueAndTheNextOneWorks(String broken) {
        String next = newOrder();

        send(broken, event(UUID.randomUUID(), next));

        waitForSaga(next);
        assertThat(deadLetter(LIMIT.toMillis())).isEqualTo(broken);
    }

    @Test
    void anEventWithAWrongValueGoesToTheDeadLetterQueue() {
        String wrong = event(UUID.randomUUID(), newOrder()).replace("1200", "0");

        send(wrong);

        assertThat(deadLetter(LIMIT.toMillis())).isEqualTo(wrong);
    }

    @Test
    void anotherOrderWithAKnownNumberGoesToTheDeadLetterQueue() {
        String order = newOrder();
        String second = event(UUID.randomUUID(), order);

        send(event(UUID.randomUUID(), order), second);

        assertThat(deadLetter(LIMIT.toMillis())).isEqualTo(second);
        assertThat(sagasOf(order)).isEqualTo(1);
    }

    /** RabbitMQ counts every try, and after 20 tries it moves the event to the dead letter queue. */
    @Test
    void anEventWaitsWhileTheDatabaseIsDownAndCostsOnlyOneTry(CapturedOutput log) throws Exception {
        String order = newOrder();

        databaseControl("ALTER DATABASE test ALLOW_CONNECTIONS false");
        databaseControl("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = 'test'");
        try {
            send(event(UUID.randomUUID(), order));
            await().atMost(LIMIT).until(() -> failedTries(log, order) == 1);
            await().during(DATABASE_DOWN).atMost(LIMIT).until(() -> failedTries(log, order) == 1);
        } finally {
            databaseControl("ALTER DATABASE test ALLOW_CONNECTIONS true");
        }

        // Our own question can still get one of the closed connections, so it is asked again too.
        await().atMost(LIMIT).ignoreExceptionsInstanceOf(DataAccessException.class).until(() -> sagasOf(order) == 1);
        assertThat(deadLetter(100)).isNull();
    }

    // ---- helpers

    /** Works through another database, so it also works while the test database refuses every connection. */
    private void databaseControl(String sql) throws Exception {
        assertThat(postgres.execInContainer("psql", "-U", postgres.getUsername(), "-d", "postgres", "-c", sql)
                .getExitCode()).isZero();
    }

    private int failedTries(CapturedOutput log, String order) {
        return StringUtils.countOccurrencesOf(log.getOut(), order + " is tried again");
    }

    private String newOrder() {
        return "ORD-" + LAST_NUMBER.incrementAndGet();
    }

    /** One channel for all events, because RabbitMQ keeps their order only inside one channel. */
    private void send(String... events) {
        rabbit.invoke(channel -> {
            for (String event : events) {
                channel.send("swift.events", "order.received",
                        MessageBuilder.withBody(event.getBytes(StandardCharsets.UTF_8)).build());
            }
            return null;
        });
    }

    private void waitForSaga(String order) {
        await().atMost(LIMIT).until(() -> sagasOf(order) == 1);
    }

    private long sagasOf(String order) {
        return jdbc.sql("SELECT count(*) FROM saga WHERE order_number = :order").param("order", order)
                .query(Long.class).single();
    }

    private String deadLetter(long waitMillis) {
        Message message = rabbit.receive(QueueConfig.ORDER_RECEIVED_DEAD_QUEUE, waitMillis);
        return message == null ? null : new String(message.getBody(), StandardCharsets.UTF_8);
    }

    /** Has one field that we do not know, because a newer version of order-service can send more. */
    private String event(UUID orderId, String order) {
        return """
                {"eventId": "%s", "type": "order.received", "version": 1, "occurredAt": "2027-01-04T08:00:00Z",
                 "orderId": "%s", "sequence": 1, "newField": true,
                 "data": {"orderNumber": "%s", "clientId": "%s", "product": "Tea set", "quantity": 2,
                          "weightGrams": 1200, "recipientName": "Nimal Perera", "address": "12 Galle Road, Colombo 03",
                          "latitude": 6.9101, "longitude": 79.8508, "priority": "NORMAL"}}
                """.formatted(UUID.randomUUID(), orderId, order, UUID.randomUUID());
    }
}
