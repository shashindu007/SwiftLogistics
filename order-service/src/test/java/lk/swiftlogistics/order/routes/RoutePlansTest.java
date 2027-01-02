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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import lk.swiftlogistics.order.IntegrationTest;
import lk.swiftlogistics.order.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** The test plays integration-service: it reads the request and sends the answer of the ROS. */
@IntegrationTest
class RoutePlansTest {

    private static final Duration LIMIT = Duration.ofSeconds(30);
    private static final String ROUTES = "/api/v1/routes";
    private static final String PLAN_QUEUE = "test.route-plan-requested";
    private static final LocalDate TOMORROW = Routes.today().plusDays(1);

    @Autowired
    MockMvcTester mvc;
    @Autowired
    TestUsers users;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    RabbitTemplate rabbit;
    @Autowired
    AmqpAdmin rabbitAdmin;

    private Cookie operator;
    private Cookie client;
    private String driver;

    /** The other tests also leave packed orders, and a plan would take them. */
    @BeforeEach
    void startWithoutWaitingOrders() {
        jdbc.sql("UPDATE client_order SET status = 'OUT_FOR_DELIVERY' WHERE status = 'READY'").update();
        rabbitAdmin.purgeQueue(PLAN_QUEUE, false);
        operator = users.operator();
        client = users.newClient();
        driver = idOf(users.newDriver());
    }

    // ---- who can use it

    @Test
    void onlyAnOperatorCanPlan() {
        for (Cookie user : List.of(client, users.newDriver())) {
            assertThat(plan(user, TOMORROW, driver)).hasStatus(HttpStatus.FORBIDDEN);
            for (String address : List.of(ROUTES, ROUTES + "/waiting-orders", ROUTES + "/plans/" + UUID.randomUUID(),
                    "/api/v1/drivers")) {
                assertThat(mvc.get().uri(address).cookie(user)).as(address).hasStatus(HttpStatus.FORBIDDEN);
            }
        }
        assertThat(mvc.get().uri(ROUTES)).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void theOperatorCanChooseFromAllDrivers() {
        List<String> drivers = JsonPath.read(get("/api/v1/drivers"), "$[*].id");

        assertThat(drivers).contains(driver).doesNotContain(idOf(client), idOf(operator));
    }

    // ---- a plan from the beginning to the end

    @Test
    void eachWaitingOrderIsOnOneRouteOrFreeAgain() throws IOException {
        String first = readyOrder("NORMAL");
        String second = readyOrder("NORMAL");
        String heavy = readyOrder("NORMAL");
        newOrder("NORMAL");
        String withoutNumberInTheRos = readyOrder("NORMAL");
        jdbc.sql("UPDATE client_order SET ros_reference = NULL WHERE id = :id::uuid")
                .param("id", withoutNumberInTheRos).update();
        String driverWithoutWork = idOf(users.newDriver());

        String planId = planned(plan(operator, TOMORROW, driver, driverWithoutWork));

        String request = nextRequest();
        assertThat(problemsWithTheContract(request)).isEmpty();
        assertThat(JsonPath.<String>read(request, "$.data.planId")).isEqualTo(planId);
        assertThat(JsonPath.<List<String>>read(request, "$.data.stopIds"))
                .containsExactlyInAnyOrder(stopOf(first), stopOf(second), stopOf(heavy));
        assertThat(waitingOrders(false)).as("reserved for the plan").isEmpty();
        assertThat(statusOf(planId)).isEqualTo("REQUESTED");

        answer(plannedEvent(planId, routeOf(driver), List.of(stopOf(second), stopOf(first)), List.of(stopOf(heavy)),
                List.of()));

        waitForStatus(planId, "PLANNED");
        assertThat(JsonPath.<Integer>read(get(ROUTES + "/plans/" + planId), "$.notPlanned")).isEqualTo(1);
        assertThat(ordersOn(driver)).as("in the order of the delivery").containsExactly(second, first);
        assertThat(routesOf(driverWithoutWork)).as("this driver is free for another plan").isEmpty();
        assertThat(waitingOrders(false)).containsExactly(heavy);
    }

    @Test
    void theSecondAnswerChangesNothing() throws IOException {
        String first = readyOrder("NORMAL");
        String second = readyOrder("NORMAL");
        String planId = planned(plan(operator, TOMORROW, driver));
        String route = routeOf(driver);
        answer(plannedEvent(planId, route, List.of(stopOf(first), stopOf(second)), List.of(), List.of()));
        waitForStatus(planId, "PLANNED");

        answer(plannedEvent(planId, route, List.of(stopOf(second), stopOf(first)), List.of(), List.of()));
        answer(failedEvent(planId));
        waitUntilAllAnswersAreRead();

        assertThat(statusOf(planId)).isEqualTo("PLANNED");
        assertThat(ordersOn(driver)).containsExactly(first, second);
    }

    @Test
    void whenTheRosRefusesThePlanEverythingIsFreeAgain() throws IOException {
        String order = readyOrder("NORMAL");
        String planId = planned(plan(operator, TOMORROW, driver));

        answer(failedEvent(planId));

        waitForStatus(planId, "FAILED");
        assertThat(JsonPath.<String>read(get(ROUTES + "/plans/" + planId), "$.problem")).isEqualTo("Too many vehicles");
        assertThat(waitingOrders(false)).containsExactly(order);
        assertThat(plan(operator, TOMORROW, driver)).as("a new plan for the same day").hasStatus(HttpStatus.ACCEPTED);
    }

    @Test
    void anOrderThatTheRosDoesNotKnowIsNotPlannedAgain() throws IOException {
        String known = readyOrder("NORMAL");
        String unknown = readyOrder("NORMAL");
        String planId = planned(plan(operator, TOMORROW, driver));

        answer(plannedEvent(planId, routeOf(driver), List.of(stopOf(known)), List.of(), List.of(stopOf(unknown))));

        waitForStatus(planId, "PLANNED");
        assertThat(waitingOrders(false)).isEmpty();
        assertThat(waitingOrders(true)).contains(unknown).doesNotContain(known);
        assertThat(plan(operator, TOMORROW, idOf(users.newDriver()))).as("nothing to plan")
                .hasStatus(HttpStatus.CONFLICT);
    }

    // ---- two plans

    @Test
    void plansAtTheSameMomentNeverShareAnOrder() throws Exception {
        List<String> stops = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            stops.add(stopOf(readyOrder("NORMAL")));
        }
        List<String> drivers = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            drivers.add(idOf(users.newDriver()));
        }

        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> answers = new ArrayList<>();
        try (ExecutorService threads = Executors.newFixedThreadPool(5)) {
            for (String each : drivers) {
                answers.add(threads.submit(() -> {
                    start.await();
                    return plan(operator, TOMORROW, each).getResponse().getStatus();
                }));
            }
            start.countDown();
        }

        List<String> planned = new ArrayList<>();
        for (Future<Integer> each : answers) {
            // 409: the other plans have taken all orders.
            assertThat(each.get()).isIn(202, 409);
            if (each.get() == 202) {
                planned.addAll(JsonPath.<List<String>>read(nextRequest(), "$.data.stopIds"));
            }
        }
        assertThat(planned).containsExactlyInAnyOrderElementsOf(stops);
    }

    @Test
    void aDriverHasOneRouteForEachDay() {
        readyOrder("NORMAL");
        assertThat(plan(operator, TOMORROW, driver)).hasStatus(HttpStatus.ACCEPTED);
        String next = readyOrder("NORMAL");

        assertThat(plan(operator, TOMORROW, driver)).as("the second click").hasStatus(HttpStatus.CONFLICT);

        assertThat(waitingOrders(false)).as("not reserved by the refused plan").containsExactly(next);
        assertThat(plan(operator, TOMORROW.plusDays(1), driver)).hasStatus(HttpStatus.ACCEPTED);
    }

    // ---- the input

    @Test
    void urgentOrdersComeFirstAndThenTheOldest() {
        String oldest = readyOrder("NORMAL");
        String second = readyOrder("NORMAL");
        String urgent = readyOrder("HIGH");

        assertThat(waitingOrders(false)).containsExactly(urgent, oldest, second);
    }

    @Test
    void aWrongRequestIsRefused() {
        assertThat(plan(operator, TOMORROW, driver)).as("no order is waiting").hasStatus(HttpStatus.CONFLICT);
        readyOrder("NORMAL");

        assertThat(plan(operator, Routes.today().minusDays(1), driver)).as("yesterday").hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(plan(operator, TOMORROW)).as("no driver").hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(plan(operator, TOMORROW, driver, driver)).as("twice").hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(plan(operator, TOMORROW, idOf(client))).as("not a driver").hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(mvc.get().uri(ROUTES + "?day=tomorrow").cookie(operator)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(mvc.get().uri(ROUTES + "/plans/" + UUID.randomUUID()).cookie(operator))
                .hasStatus(HttpStatus.NOT_FOUND);
        assertThat(waitingOrders(false)).hasSize(1);
    }

    /** Both new queues. Without them in DeadLetterQueues, nobody would see these messages. */
    @Test
    void brokenMessagesAboutRoutesAreInTheListOfTheOperator() {
        jdbc.sql("DELETE FROM dead_letter").update();

        answer("{\"type\": \"route.planned\", \"data\": {\"planId\": \"" + UUID.randomUUID() + "\"}}");
        rabbit.send("", "integration.route-plan-requested.dead", message("broken"));

        await().atMost(LIMIT).untilAsserted(() -> assertThat(jdbc.sql("SELECT queue FROM dead_letter")
                .query(String.class).list())
                .containsExactlyInAnyOrder("orders.route-events", "integration.route-plan-requested"));
    }

    // ---- helpers: orders

    private String newOrder(String priority) {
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
    private String readyOrder(String priority) {
        String id = newOrder(priority);
        jdbc.sql("UPDATE client_order SET status = 'READY', ros_reference = :stop WHERE id = :id::uuid")
                .param("id", id).param("stop", stopOf(id)).update();
        return id;
    }

    private String stopOf(String orderId) {
        return "STOP-" + orderId;
    }

    private List<String> waitingOrders(boolean withProblem) {
        return JsonPath.read(get(ROUTES + "/waiting-orders?size=50&problem=" + withProblem), "$.items[*].orderId");
    }

    // ---- helpers: routes

    private MvcTestResult plan(Cookie user, LocalDate day, String... drivers) {
        String vehicles = Arrays.stream(drivers)
                .map(each -> "{\"driverId\": \"" + each + "\", \"maxWeightGrams\": 500000}")
                .collect(Collectors.joining(", "));
        return mvc.post().uri(ROUTES + "/plan").cookie(user).contentType(MediaType.APPLICATION_JSON)
                .content("{\"day\": \"" + day + "\", \"vehicles\": [" + vehicles + "]}").exchange();
    }

    private String planned(MvcTestResult answer) {
        assertThat(answer).hasStatus(HttpStatus.ACCEPTED);
        return JsonPath.read(bodyOf(answer), "$.id");
    }

    private String statusOf(String planId) {
        return JsonPath.read(get(ROUTES + "/plans/" + planId), "$.status");
    }

    private void waitForStatus(String planId, String status) {
        await().atMost(LIMIT).until(() -> statusOf(planId).equals(status));
    }

    private List<String> routesOf(String driverId) {
        return JsonPath.read(get(ROUTES + "?day=" + TOMORROW), "$[?(@.driverId == '" + driverId + "')].id");
    }

    private String routeOf(String driverId) {
        return routesOf(driverId).getFirst();
    }

    private List<String> ordersOn(String driverId) {
        return JsonPath.read(get(ROUTES + "?day=" + TOMORROW),
                "$[?(@.driverId == '" + driverId + "')].stops[*].orderId");
    }

    // ---- helpers: events

    private String nextRequest() {
        Message message = rabbit.receive(PLAN_QUEUE, LIMIT.toMillis());
        return new String(message.getBody(), StandardCharsets.UTF_8);
    }

    private String plannedEvent(String planId, String route, List<String> stops, List<String> notPlanned,
                                List<String> unknown) throws IOException {
        return event("route.planned", """
                {"planId": "%s", "routes": [{"vehicleId": "%s", "stopIds": %s, "distanceMeters": 12000}],
                 "notPlanned": %s, "unknownStops": %s}
                """.formatted(planId, route, list(stops), list(notPlanned), list(unknown)));
    }

    private String failedEvent(String planId) throws IOException {
        return event("route.plan.failed", "{\"planId\": \"" + planId + "\", \"reason\": \"Too many vehicles\"}");
    }

    /** Also checks the contract, so the test never sends something that integration-service would not send. */
    private String event(String type, String data) throws IOException {
        String event = """
                {"eventId": "%s", "type": "%s", "version": 1, "occurredAt": "2027-01-04T08:00:00Z", "data": %s}
                """.formatted(UUID.randomUUID(), type, data);
        assertThat(problemsWithTheContract(event)).isEmpty();
        return event;
    }

    private String list(List<String> values) {
        return values.stream().map(each -> "\"" + each + "\"").collect(Collectors.joining(", ", "[", "]"));
    }

    private void answer(String event) {
        String type = JsonPath.read(event, "$.type");
        rabbit.send("swift.events", type, message(event));
    }

    private Message message(String content) {
        return MessageBuilder.withBody(content.getBytes(StandardCharsets.UTF_8)).build();
    }

    /** The events are read one after the other. So when an answer for a new plan is saved, the others are finished. */
    private void waitUntilAllAnswersAreRead() throws IOException {
        readyOrder("NORMAL");
        String planId = planned(plan(operator, TOMORROW, idOf(users.newDriver())));
        answer(failedEvent(planId));
        waitForStatus(planId, "FAILED");
    }

    private List<com.networknt.schema.Error> problemsWithTheContract(String event) throws IOException {
        String type = JsonPath.read(event, "$.type");
        String contract = Files.readString(Path.of("../contracts/events/" + type + ".v1.schema.json"));
        Schema schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(contract);
        return schema.validate(event, InputFormat.JSON);
    }

    // ---- helpers: requests

    private String idOf(Cookie user) {
        return JsonPath.read(bodyOf(mvc.get().uri("/api/v1/auth/me").cookie(user).exchange()), "$.id");
    }

    private String get(String address) {
        MvcTestResult answer = mvc.get().uri(address).cookie(operator).exchange();
        assertThat(answer).hasStatusOk();
        return bodyOf(answer);
    }

    private String bodyOf(MvcTestResult result) {
        return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }
}
