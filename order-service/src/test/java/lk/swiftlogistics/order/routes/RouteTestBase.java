package lk.swiftlogistics.order.routes;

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
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import lk.swiftlogistics.order.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** The helpers for the tests of routes. They play integration-service: they read requests and send answers of the ROS. */
abstract class RouteTestBase {

    static final Duration LIMIT = Duration.ofSeconds(30);
    static final String ROUTES = "/api/v1/routes";
    static final LocalDate TOMORROW = Routes.today().plusDays(1);

    @Autowired
    MockMvcTester mvc;
    @Autowired
    TestUsers users;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    RabbitTemplate rabbit;

    Cookie operator;
    Cookie client;
    String driver;

    /** The other tests also leave packed orders, and a plan would take them. */
    @BeforeEach
    void startWithoutWaitingOrders() {
        jdbc.sql("UPDATE client_order SET status = 'OUT_FOR_DELIVERY' WHERE status = 'READY'").update();
        operator = users.operator();
        client = users.newClient();
        driver = idOf(users.newDriver());
    }

    // ---- helpers: orders

    String newOrder(String priority) {
        MvcTestResult answer = mvc.post().uri("/api/v1/orders").cookie(client)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"product": "Tea set", "quantity": 2, "weightGrams": 1200,
                         "recipientName": "Nimal Perera", "address": "12 Galle Road, Colombo 03",
                         "latitude": 6.9101, "longitude": 79.8508, "priority": "%s"}
                        """.formatted(priority)).exchange();
        return JsonPath.read(bodyOf(answer), "$.id");
    }

    /** An order with a packed package. The ROS knows it. */
    String readyOrder(String priority) {
        String id = newOrder(priority);
        jdbc.sql("UPDATE client_order SET status = 'READY', ros_reference = :stop WHERE id = :id::uuid")
                .param("id", id).param("stop", stopOf(id)).update();
        return id;
    }

    String stopOf(String orderId) {
        return "STOP-" + orderId;
    }

    List<String> waitingOrders(boolean withProblem) {
        return JsonPath.read(get(ROUTES + "/waiting-orders?size=50&problem=" + withProblem), "$.items[*].orderId");
    }

    // ---- helpers: routes

    MvcTestResult plan(Cookie user, LocalDate day, String... drivers) {
        String vehicles = Arrays.stream(drivers)
                .map(each -> "{\"driverId\": \"" + each + "\", \"maxWeightGrams\": 500000}")
                .collect(Collectors.joining(", "));
        return mvc.post().uri(ROUTES + "/plan").cookie(user).contentType(MediaType.APPLICATION_JSON)
                .content("{\"day\": \"" + day + "\", \"vehicles\": [" + vehicles + "]}").exchange();
    }

    String planned(MvcTestResult answer) {
        assertThat(answer).hasStatus(HttpStatus.ACCEPTED);
        return JsonPath.read(bodyOf(answer), "$.id");
    }

    String statusOf(String planId) {
        return JsonPath.read(get(ROUTES + "/plans/" + planId), "$.status");
    }

    void waitForStatus(String planId, String status) {
        await().atMost(LIMIT).until(() -> statusOf(planId).equals(status));
    }

    List<String> routesOf(String driverId) {
        return JsonPath.read(get(ROUTES + "?day=" + TOMORROW), "$.routes[?(@.driverId == '" + driverId + "')].id");
    }

    String routeOf(String driverId) {
        return routesOf(driverId).getFirst();
    }

    List<String> ordersOn(String driverId) {
        return JsonPath.read(get(ROUTES + "?day=" + TOMORROW),
                "$.routes[?(@.driverId == '" + driverId + "')].stops[*].orderId");
    }

    /** A route of this driver with these orders, in this order. */
    String plannedRoute(String driverId, String... orders) throws IOException {
        String planId = planned(plan(operator, TOMORROW, driverId));
        String route = routeOf(driverId);
        answer(plannedEvent(planId, route, Arrays.stream(orders).map(this::stopOf).toList(), List.of(), List.of()));
        waitForStatus(planId, "PLANNED");
        return route;
    }

    String problemOf(String planId) {
        return JsonPath.read(get(ROUTES + "/plans/" + planId), "$.problem");
    }

    // ---- helpers: events

    /** The event of this plan, as soon as it is sent. */
    String requestOf(String planId) {
        return await().atMost(LIMIT).until(() -> jdbc.sql("""
                        SELECT payload FROM outbox
                        WHERE type = 'route.plan.requested' AND payload LIKE :planId AND sent_at IS NOT NULL
                        """).param("planId", "%" + planId + "%").query(String.class).optional(), Optional::isPresent)
                .orElseThrow();
    }

    String plannedEvent(String planId, String route, List<String> stops, List<String> notPlanned,
                                List<String> unknown) throws IOException {
        return event("route.planned", """
                {"planId": "%s", "routes": [{"vehicleId": "%s", "stopIds": %s, "distanceMeters": 12000}],
                 "notPlanned": %s, "unknownStops": %s}
                """.formatted(planId, route, list(stops), list(notPlanned), list(unknown)));
    }

    String failedEvent(String planId) throws IOException {
        return event("route.plan.failed", "{\"planId\": \"" + planId + "\", \"reason\": \"Too many vehicles\"}");
    }

    /** Also checks the contract, so the test never sends something that integration-service would not send. */
    String event(String type, String data) throws IOException {
        String event = """
                {"eventId": "%s", "type": "%s", "version": 1, "occurredAt": "2027-01-04T08:00:00Z", "data": %s}
                """.formatted(UUID.randomUUID(), type, data);
        assertThat(problemsWithTheContract(event)).isEmpty();
        return event;
    }

    String list(List<String> values) {
        return values.stream().map(each -> "\"" + each + "\"").collect(Collectors.joining(", ", "[", "]"));
    }

    void answer(String event) {
        String type = JsonPath.read(event, "$.type");
        rabbit.send("swift.events", type, message(event));
    }

    Message message(String content) {
        return MessageBuilder.withBody(content.getBytes(StandardCharsets.UTF_8)).build();
    }

    /** The events are read one after the other. So when an answer for a new plan is saved, the others are finished. */
    void waitUntilAllAnswersAreRead() throws IOException {
        readyOrder("NORMAL");
        String planId = planned(plan(operator, TOMORROW, idOf(users.newDriver())));
        answer(failedEvent(planId));
        waitForStatus(planId, "FAILED");
    }

    List<com.networknt.schema.Error> problemsWithTheContract(String event) throws IOException {
        String type = JsonPath.read(event, "$.type");
        String contract = Files.readString(Path.of("../contracts/events/" + type + ".v1.schema.json"));
        Schema schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(contract);
        return schema.validate(event, InputFormat.JSON);
    }

    // ---- helpers: requests

    String idOf(Cookie user) {
        return JsonPath.read(bodyOf(mvc.get().uri("/api/v1/auth/me").cookie(user).exchange()), "$.id");
    }

    String get(String address) {
        MvcTestResult answer = mvc.get().uri(address).cookie(operator).exchange();
        assertThat(answer).hasStatusOk();
        return bodyOf(answer);
    }

    String bodyOf(MvcTestResult result) {
        return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }
}
