package lk.swiftlogistics.order.deadletters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lk.swiftlogistics.order.IntegrationTest;
import lk.swiftlogistics.order.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class DeadLetterTest {

    private static final Duration LIMIT = Duration.ofSeconds(30);
    private static final String LETTERS = "/api/v1/dead-letters";
    /** A queue of integration-service. Nobody reads it in this test, so we can look at the messages. */
    private static final String WORK_QUEUE = "integration.order-received";
    /** 0xFF is no text in UTF-8, and PostgreSQL cannot save a zero byte as text. */
    private static final byte[] NOT_TEXT = {(byte) 0xFF, 0, 'a'};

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
    @Autowired
    PostgreSQLContainer postgres;
    @Autowired
    RabbitMQContainer rabbitMq;

    private Cookie operator;

    @BeforeEach
    void startWithoutMessages() {
        jdbc.sql("DELETE FROM dead_letter").update();
        rabbitAdmin.declareQueue(new Queue(WORK_QUEUE));
        operator = users.operator();
    }

    @AfterEach
    void removeTheWorkQueue() {
        rabbitAdmin.deleteQueue(WORK_QUEUE);
    }

    // ---- the list

    @Test
    void aBrokenMessageIsInTheListWithItsReason() {
        rabbit.send("swift.events", "order.confirmed", message("broken \0 message".getBytes(StandardCharsets.UTF_8)));

        Map<String, Object> letter = waitForOneLetter();

        assertThat(letter).containsEntry("queue", "orders.integration-events").containsEntry("reason", "rejected")
                .containsEntry("content", "broken \0 message").containsEntry("size", 16).containsEntry("times", 1)
                .containsKeys("id", "arrivedAt");
    }

    @Test
    void theListHasPagesAndShowsOnlyTheBeginningOfALongMessage() {
        sendToDeadLetterQueue("x".repeat(10_000).getBytes(StandardCharsets.UTF_8));
        waitForOneLetter();
        sendToDeadLetterQueue("second".getBytes(StandardCharsets.UTF_8));
        await().atMost(LIMIT).until(() -> openLetters() == 2);

        Map<String, Object> first = JsonPath.read(list("?size=1"), "$.items[0]");
        List<String> secondPage = JsonPath.read(list("?size=1&page=1"), "$.items[*].content");

        assertThat(first).containsEntry("content", "x".repeat(4000)).containsEntry("size", 10_000);
        assertThat(secondPage).containsExactly("second");
    }

    // ---- send again

    @Test
    void sendAgainPutsTheSameBytesIntoTheWorkQueue() {
        sendToDeadLetterQueue(NOT_TEXT);
        String id = idOf(waitForOneLetter());

        assertThat(post(operator, id, "resend")).hasStatus(HttpStatus.NO_CONTENT);

        assertThat(rabbit.receive(WORK_QUEUE, LIMIT.toMillis()).getBody()).isEqualTo(NOT_TEXT);
        assertThat(openLetters()).isZero();
        assertThat(closedBy(id)).isEqualTo("Operator, sent again: true");
        assertThat(post(operator, id, "resend")).as("the second click").hasStatus(HttpStatus.CONFLICT);
        assertThat(rabbit.receive(WORK_QUEUE)).isNull();
    }

    @Test
    void aMessageThatFailsAgainIsOpenAgain() {
        rabbit.send("swift.events", "order.confirmed", message("broken".getBytes(StandardCharsets.UTF_8)));
        String id = idOf(waitForOneLetter());

        assertThat(post(operator, id, "resend")).hasStatus(HttpStatus.NO_CONTENT);

        await().atMost(LIMIT).until(() -> openLetters() == 1);
        assertThat(waitForOneLetter()).containsEntry("id", id).containsEntry("times", 2);
    }

    @Test
    void whileRabbitMqIsDownTheMessageStaysOpen() throws Exception {
        sendToDeadLetterQueue(NOT_TEXT);
        String id = idOf(waitForOneLetter());
        rabbitMqControl("stop_app");
        try {
            assertThat(post(operator, id, "resend")).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
            assertThat(openLetters()).isEqualTo(1);
        } finally {
            rabbitMqControl("start_app");
        }

        await().atMost(LIMIT).until(() -> post(operator, id, "resend").getResponse().getStatus() == 204);
        assertThat(rabbit.receive(WORK_QUEUE, LIMIT.toMillis()).getBody()).isEqualTo(NOT_TEXT);
    }

    // ---- save

    @Test
    void whileTheDatabaseIsDownTheListenerKeepsTheMessage(CapturedOutput log) throws Exception {
        databaseControl("ALTER DATABASE test ALLOW_CONNECTIONS false");
        databaseControl("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = 'test'");
        try {
            sendToDeadLetterQueue(NOT_TEXT);
            await().atMost(LIMIT).until(() -> log.getOut().contains("waits until we can save it"));
            // Long enough for a second try.
            await().during(Duration.ofSeconds(8)).atMost(LIMIT).until(() -> messagesInTheDeadLetterQueue() == 0);
        } finally {
            databaseControl("ALTER DATABASE test ALLOW_CONNECTIONS true");
        }

        // Our own question can still get one of the closed connections, so it is asked again too.
        await().atMost(LIMIT).ignoreExceptionsInstanceOf(DataAccessException.class).until(() -> openLetters() == 1);
        assertThat(log.getOut()).containsOnlyOnce("waits until we can save it");
        assertThat(waitForOneLetter()).containsEntry("times", 1);
    }

    // ---- close

    @Test
    void aClosedMessageIsGoneAndIsNotSent() {
        sendToDeadLetterQueue(NOT_TEXT);
        String id = idOf(waitForOneLetter());

        assertThat(post(operator, id, "close")).hasStatus(HttpStatus.NO_CONTENT);

        assertThat(openLetters()).isZero();
        assertThat(closedBy(id)).isEqualTo("Operator, sent again: false");
        assertThat(post(operator, id, "close")).hasStatus(HttpStatus.CONFLICT);
        assertThat(post(operator, id, "resend")).hasStatus(HttpStatus.CONFLICT);
        assertThat(rabbit.receive(WORK_QUEUE)).isNull();
    }

    // ---- who can use it

    @Test
    void onlyAnOperatorCanUseIt() {
        String id = UUID.randomUUID().toString();
        for (Cookie user : List.of(users.newClient(), users.newDriver())) {
            assertThat(mvc.get().uri(LETTERS).cookie(user)).hasStatus(HttpStatus.FORBIDDEN);
            assertThat(post(user, id, "resend")).hasStatus(HttpStatus.FORBIDDEN);
            assertThat(post(user, id, "close")).hasStatus(HttpStatus.FORBIDDEN);
        }
        assertThat(mvc.get().uri(LETTERS)).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(post(operator, id, "resend")).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(post(operator, id, "close")).hasStatus(HttpStatus.NOT_FOUND);
    }

    // ---- helpers

    private Message message(byte[] content) {
        return MessageBuilder.withBody(content).build();
    }

    /** As if integration-service could not handle it. */
    private void sendToDeadLetterQueue(byte[] content) {
        rabbit.send("", WORK_QUEUE + ".dead", message(content));
    }

    private Map<String, Object> waitForOneLetter() {
        await().atMost(LIMIT).until(() -> openLetters() == 1);
        return JsonPath.read(list(""), "$.items[0]");
    }

    private String idOf(Map<String, Object> letter) {
        return (String) letter.get("id");
    }

    private int openLetters() {
        return jdbc.sql("SELECT count(*) FROM dead_letter WHERE closed_at IS NULL").query(Integer.class).single();
    }

    private long messagesInTheDeadLetterQueue() {
        return rabbitAdmin.getQueueInfo(WORK_QUEUE + ".dead").getMessageCount();
    }

    private String closedBy(String id) {
        return jdbc.sql("""
                        SELECT name || ', sent again: ' || sent_again
                        FROM dead_letter JOIN app_user ON app_user.id = closed_by WHERE dead_letter.id = :id
                        """)
                .param("id", UUID.fromString(id)).query(String.class).single();
    }

    private String list(String parameters) {
        MvcTestResult answer = mvc.get().uri(LETTERS + parameters).cookie(operator).exchange();
        assertThat(answer).hasStatusOk();
        return new String(answer.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }

    private MvcTestResult post(Cookie user, String id, String action) {
        return mvc.post().uri(LETTERS + "/" + id + "/" + action).cookie(user).exchange();
    }

    /** Stops only RabbitMQ inside the container. A restart of the container would change its port. */
    private void rabbitMqControl(String command) throws Exception {
        assertThat(rabbitMq.execInContainer("rabbitmqctl", command).getExitCode()).isZero();
    }

    /** Works through another database, so it also works while the test database refuses every connection. */
    private void databaseControl(String sql) throws Exception {
        assertThat(postgres.execInContainer("psql", "-U", postgres.getUsername(), "-d", "postgres", "-c", sql)
                .getExitCode()).isZero();
    }
}
