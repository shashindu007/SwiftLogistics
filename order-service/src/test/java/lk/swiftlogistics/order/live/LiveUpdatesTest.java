package lk.swiftlogistics.order.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import lk.swiftlogistics.order.IntegrationTest;
import lk.swiftlogistics.order.TestUsers;
import lk.swiftlogistics.order.common.OrderChanged;
import lk.swiftlogistics.order.common.RouteChanged;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.rabbitmq.RabbitMQContainer;

@IntegrationTest
class LiveUpdatesTest {

    private static final Duration LIMIT = Duration.ofSeconds(30);

    @Autowired
    JdbcClient jdbc;
    @Autowired
    MockMvcTester mvc;
    @Autowired
    TestUsers users;
    @Autowired
    RabbitTemplate rabbit;
    @Autowired
    RabbitMQContainer rabbitMq;
    @Autowired
    ApplicationEventPublisher changes;
    @Autowired
    TransactionTemplate transaction;
    @Autowired
    JwtEncoder tokens;

    @Test
    void onlyTheOwnerAndTheOperatorGetAMessage() {
        Cookie client = users.newClient();
        Cookie otherClient = users.newClient();
        MvcTestResult ofClient = openStream(client);
        MvcTestResult ofOtherClient = openStream(otherClient);
        MvcTestResult ofOperator = openStream(users.operator());

        String order = submit(client);
        waitForMessage(ofClient, order);
        waitForMessage(ofOperator, order);
        String otherOrder = submit(otherClient);
        waitForMessage(ofOtherClient, otherOrder);
        waitForMessage(ofOperator, otherOrder);

        // RabbitMQ keeps the order of the messages. So a wrong message would already be here.
        assertThat(textOf(ofClient)).doesNotContain(otherOrder);
        assertThat(textOf(ofOtherClient)).doesNotContain(order);
    }

    @Test
    void aNewStatusGivesAMessageWithOnlyTheId() {
        Cookie client = users.newClient();
        String order = submit(client);
        MvcTestResult stream = openStream(client);

        rabbit.send("swift.events", "saga.step.changed", MessageBuilder.withBody("""
                {"eventId": "%s", "type": "saga.step.changed", "version": 1, "occurredAt": "2027-01-04T08:00:00Z",
                 "orderId": "%s", "sequence": 2,
                 "data": {"orderNumber": "ORD-1", "step": "CMS", "status": "RUNNING"}}
                """.formatted(UUID.randomUUID(), order).getBytes(StandardCharsets.UTF_8)).build());

        waitForMessage(stream, order);
        assertThat(textOf(stream)).contains("event:order-changed\ndata: {\"id\":\"" + order + "\"}\n\n")
                .doesNotContain("PROCESSING", "Tea set");
    }

    @Test
    void onlyAnOperatorHearsOfADeadLetter() {
        Cookie client = users.newClient();
        MvcTestResult ofClient = openStream(client);
        MvcTestResult ofOperator = openStream(users.operator());

        rabbit.send("swift.events", "order.confirmed", MessageBuilder.withBody(
                ("broken " + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8)).build());

        waitForMessage(ofOperator, "event:dead-letters-changed\ndata: {}\n\n");
        waitForMessage(ofClient, submit(client));
        assertThat(textOf(ofClient)).doesNotContain("dead-letters-changed");
    }

    @Test
    void onlyTheDriverOfTheRouteAndTheOperatorHearOfANewRoute() {
        Cookie driver = users.newDriver();
        MvcTestResult ofDriver = openStream(driver);
        MvcTestResult ofOtherDriver = openStream(users.newDriver());
        MvcTestResult ofOperator = openStream(users.operator());

        changes.publishEvent(new RouteChanged(UUID.fromString(idOf(driver))));

        waitForMessage(ofDriver, "event:route-changed\ndata: {}\n\n");
        waitForMessage(ofOperator, "event:route-changed");
        assertThat(textOf(ofOtherDriver)).doesNotContain("route-changed");
    }

    /** For example when the warehouse has loaded the package. */
    @Test
    void theDriverHearsOfTheOrdersOnTheOwnRoute() {
        Cookie driver = users.newDriver();
        String order = submit(users.newClient());
        putOnARoute(order, idOf(driver));
        MvcTestResult ofDriver = openStream(driver);
        MvcTestResult ofOtherDriver = openStream(users.newDriver());
        MvcTestResult ofOperator = openStream(users.operator());

        changes.publishEvent(new OrderChanged(UUID.fromString(order)));

        waitForMessage(ofDriver, "event:order-changed\ndata: {\"id\":\"" + order + "\"}\n\n");
        waitForMessage(ofOperator, order);
        assertThat(textOf(ofOtherDriver)).doesNotContain(order);
    }

    @Test
    void aChangeThatIsNotSavedGivesNoMessage() {
        Cookie client = users.newClient();
        MvcTestResult stream = openStream(client);
        String order = submit(client);
        waitForMessage(stream, order);

        transaction.executeWithoutResult(status -> {
            changes.publishEvent(new OrderChanged(UUID.fromString(order)));
            status.setRollbackOnly();
        });
        // The messages come one after the other. So when this one is here, the wrong one would be here too.
        waitForMessage(stream, submit(client));

        assertThat(textOf(stream)).containsOnlyOnce(order);
    }

    @Test
    void liveUpdatesWorkAgainAfterARestartOfRabbitMq() throws Exception {
        Cookie client = users.newClient();
        String order = submit(client);
        MvcTestResult stream = openStream(client);
        rabbitMqControl("stop_app");
        rabbitMqControl("start_app");

        // A message can be lost while the connection to RabbitMQ is new. So the change is published again and again.
        await().atMost(LIMIT).pollInterval(Duration.ofSeconds(1)).until(() -> {
            changes.publishEvent(new OrderChanged(UUID.fromString(order)));
            return textOf(stream).contains(order);
        });
    }

    @Test
    void theStreamEndsTogetherWithTheLogin() {
        // A token has no parts of a second.
        Instant end = Instant.now().plusSeconds(4).truncatedTo(ChronoUnit.SECONDS);
        Cookie almostOver = new Cookie("session", tokens.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(),
                JwtClaimsSet.builder().issuer("swiftlogistics").subject(UUID.randomUUID().toString())
                        .claim("role", "CLIENT").issuedAt(Instant.now()).expiresAt(end).build())).getTokenValue());

        MvcTestResult stream = openStream(almostOver);

        // This method waits until the answer is complete, and fails after 10 seconds.
        stream.getMvcResult().getAsyncResult(10_000);
        assertThat(Instant.now()).isBetween(end, end.plusSeconds(3));
    }

    @Test
    void aUserCanOpenFivePagesAndNotMore() {
        Cookie client = users.newClient();
        for (int i = 0; i < 5; i++) {
            assertThat(openStream(client)).hasStatusOk().hasContentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM);
        }

        assertThat(openStream(client)).hasStatus(HttpStatus.TOO_MANY_REQUESTS)
                .hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(openStream(users.newClient())).as("another user").hasStatusOk();
    }

    @Test
    void withoutALoginThereIsNoStream() {
        assertThat(mvc.get().uri("/api/v1/stream").accept(MediaType.TEXT_EVENT_STREAM).exchange())
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }

    // ---- helpers

    /** Returns at once. The text of the answer grows later. */
    private MvcTestResult openStream(Cookie session) {
        return mvc.get().uri("/api/v1/stream").accept(MediaType.TEXT_EVENT_STREAM).cookie(session).asyncExchange();
    }

    private String idOf(Cookie user) {
        return JsonPath.read(textOf(mvc.get().uri("/api/v1/auth/me").cookie(user).exchange()), "$.id");
    }

    private void putOnARoute(String order, String driver) {
        jdbc.sql("""
                        WITH plan AS (
                            INSERT INTO route_plan (id, day, requested_by)
                            VALUES (uuidv7(), current_date, :driver::uuid) RETURNING id
                        ), new_route AS (
                            INSERT INTO route (id, plan_id, day, driver_id, max_weight_grams)
                            SELECT uuidv7(), id, current_date, :driver::uuid, 1000 FROM plan RETURNING id
                        )
                        INSERT INTO route_stop (order_id, route_id, position) SELECT :order::uuid, id, 1 FROM new_route
                        """)
                .param("order", order)
                .param("driver", driver)
                .update();
    }

    private String textOf(MvcTestResult stream) {
        return new String(stream.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }

    private void waitForMessage(MvcTestResult stream, String text) {
        await().atMost(LIMIT).until(() -> textOf(stream).contains(text));
    }

    private void rabbitMqControl(String command) throws Exception {
        assertThat(rabbitMq.execInContainer("rabbitmqctl", command).getExitCode()).isZero();
    }

    private String submit(Cookie client) {
        MvcTestResult result = mvc.post().uri("/api/v1/orders").cookie(client)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"product": "Tea set", "quantity": 2, "weightGrams": 1200,
                         "recipientName": "Nimal Perera", "address": "12 Galle Road, Colombo 03",
                         "latitude": 6.9101, "longitude": 79.8508, "priority": "NORMAL"}
                        """).exchange();
        return JsonPath.read(new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8), "$.id");
    }
}
