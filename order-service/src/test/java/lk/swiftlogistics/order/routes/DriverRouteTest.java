package lk.swiftlogistics.order.routes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import lk.swiftlogistics.order.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** The page of the driver. */
@IntegrationTest
class DriverRouteTest extends RouteTestBase {

    private static final String DELIVERED = "{\"result\": \"DELIVERED\"}";
    private static final String NOBODY_THERE = """
            {"result": "FAILED", "reason": "RECIPIENT_NOT_AVAILABLE", "note": "The gate was closed"}
            """;

    private Cookie driverLogin;
    private String first;
    private String second;

    /** Two packages on the vehicle, and the route is today. */
    @BeforeEach
    void startTheDay() throws IOException {
        driverLogin = users.newDriver();
        first = readyOrder("NORMAL");
        second = readyOrder("HIGH");
        String route = plannedRoute(idOf(driverLogin), second, first);
        jdbc.sql("UPDATE route SET day = :today WHERE id = :id::uuid").param("today", Routes.today())
                .param("id", route).update();
        setStatus(first, "OUT_FOR_DELIVERY");
        setStatus(second, "OUT_FOR_DELIVERY");
    }

    @Test
    void aDriverSeesOnlyTheOwnStopsOfTodayInTheRightOrder() throws IOException {
        Cookie tomorrow = users.newDriver();
        plannedRoute(idOf(tomorrow), readyOrder("NORMAL"));

        String route = routeOf(driverLogin);

        assertThat(JsonPath.<String>read(route, "$.day")).isEqualTo(Routes.today().toString());
        assertThat(JsonPath.<List<String>>read(route, "$.stops[*].orderId")).containsExactly(second, first);
        assertThat(JsonPath.<String>read(route, "$.stops[0].recipientName")).isEqualTo("Nimal Perera");
        assertThat(JsonPath.<List<String>>read(routeOf(tomorrow), "$.stops")).as("the route is tomorrow").isEmpty();
        assertThat(JsonPath.<List<String>>read(routeOf(users.newDriver()), "$.stops")).as("no route").isEmpty();
    }

    @Test
    void theClientSeesADeliveryAtOnce() {
        MvcTestResult live = mvc.get().uri("/api/v1/stream").accept(MediaType.TEXT_EVENT_STREAM).cookie(client)
                .asyncExchange();

        MvcTestResult answer = finish(driverLogin, second, DELIVERED);

        assertThat(answer).hasStatusOk();
        assertThat(JsonPath.<String>read(bodyOf(answer), "$.stops[0].status")).isEqualTo("DELIVERED");
        await().atMost(LIMIT).until(() -> bodyOf(live).contains(second));
        String history = historyOf(second);
        assertThat(JsonPath.<String>read(history, "$[-1].status")).isEqualTo("DELIVERED");
        assertThat(JsonPath.<String>read(history, "$[-1].at")).startsWith("20");
        assertThat(JsonPath.<List<String>>read(get(ROUTES), "$.routes[*].stops[?(@.finishedAt)].orderId"))
                .as("the operator sees it too").contains(second).doesNotContain(first);
    }

    @Test
    void aFailedDeliveryHasAReason() {
        assertThat(finish(driverLogin, first, NOBODY_THERE)).hasStatusOk();

        assertThat(JsonPath.<String>read(historyOf(first), "$[-1].status")).isEqualTo("DELIVERY_FAILED");
        assertThat(JsonPath.<String>read(historyOf(first), "$[-1].reason")).isEqualTo("RECIPIENT_NOT_AVAILABLE");
        assertThat(historyOf(first)).as("the note is only for the operator").doesNotContain("gate");
        assertThat(get(ROUTES)).contains("The gate was closed");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"result\": \"FAILED\"}",
            "{\"result\": \"FAILED\", \"reason\": \"TOO_TIRED\"}",
            "{\"result\": \"DELIVERED\", \"reason\": \"DAMAGED\"}",
            "{\"result\": \"FAILED\", \"reason\": \"OTHER\", \"note\": \"\\u0000\"}"})
    void aResultThatMakesNoSenseIsRefused(String result) {
        assertThat(finish(driverLogin, first, result)).hasStatus(HttpStatus.BAD_REQUEST);

        assertThat(statusOfOrder(first)).isEqualTo("OUT_FOR_DELIVERY");
    }

    @Test
    void theSameResultAgainChangesNothingButAnotherOneIsRefused() {
        finish(driverLogin, first, NOBODY_THERE);
        String history = historyOf(first);

        assertThat(finish(driverLogin, first, NOBODY_THERE)).hasStatusOk();
        assertThat(finish(driverLogin, first, DELIVERED)).hasStatus(HttpStatus.CONFLICT);

        assertThat(historyOf(first)).isEqualTo(history);
        assertThat(savedResults(first)).isEqualTo(1);
    }

    /** For example: the driver taps twice, and the phone sends both requests. */
    @Test
    void tenRequestsAtTheSameMomentSaveOneResult() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> answers = new ArrayList<>();
        try (ExecutorService threads = Executors.newFixedThreadPool(10)) {
            for (int i = 0; i < 10; i++) {
                String result = i % 2 == 0 ? DELIVERED : NOBODY_THERE;
                answers.add(threads.submit(() -> {
                    start.await();
                    return finish(driverLogin, first, result).getResponse().getStatus();
                }));
            }
            start.countDown();
        }

        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> answer : answers) {
            statuses.add(answer.get());
        }
        assertThat(statuses).as("five times the same result, five times another one")
                .containsExactlyInAnyOrder(200, 200, 200, 200, 200, 409, 409, 409, 409, 409);
        assertThat(savedResults(first)).isEqualTo(1);
    }

    @Test
    void aPackageThatIsNotOnTheVehicleCannotBeDelivered() {
        setStatus(first, "READY");

        assertThat(finish(driverLogin, first, DELIVERED)).hasStatus(HttpStatus.CONFLICT);

        assertThat(statusOfOrder(first)).isEqualTo("READY");
        assertThat(JsonPath.<List<String>>read(routeOf(driverLogin), "$.stops[*].finishedAt")).isEmpty();
    }

    @Test
    void theStopOfAnotherDriverLooksLikeAnUnknownOne() {
        Cookie other = users.newDriver();

        assertThat(finish(other, first, DELIVERED)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(finish(other, UUID.randomUUID().toString(), DELIVERED)).hasStatus(HttpStatus.NOT_FOUND);

        assertThat(statusOfOrder(first)).isEqualTo("OUT_FOR_DELIVERY");
    }

    /** RabbitMQ can send an event again, a long time after the delivery. */
    @Test
    void aLateEventDoesNotChangeADeliveredOrder() {
        finish(driverLogin, first, DELIVERED);

        answer("""
                {"eventId": "%s", "type": "package.status.changed", "version": 1, "orderId": "%s", "sequence": 90,
                 "occurredAt": "2027-01-04T08:00:00Z", "data": {"packageNumber": "PKG-1", "status": "LOADED"}}
                """.formatted(UUID.randomUUID(), first));

        await().atMost(LIMIT).until(() -> eventsOf(first) == 2);
        assertThat(statusOfOrder(first)).isEqualTo("DELIVERED");
        assertThat(JsonPath.<String>read(historyOf(first), "$[-1].status")).isEqualTo("DELIVERED");
    }

    @Test
    void onlyADriverCanOpenThesePages() {
        for (Cookie user : List.of(client, operator)) {
            assertThat(mvc.get().uri("/api/v1/driver/route").cookie(user)).hasStatus(HttpStatus.FORBIDDEN);
            assertThat(finish(user, first, DELIVERED)).hasStatus(HttpStatus.FORBIDDEN);
        }
        assertThat(mvc.get().uri("/api/v1/driver/route")).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.get().uri("/api/v1/drivers").cookie(driverLogin)).as("the list of all drivers")
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    // ---- helpers

    private MvcTestResult finish(Cookie user, String order, String result) {
        return mvc.post().uri("/api/v1/driver/stops/" + order + "/result").cookie(user)
                .contentType(MediaType.APPLICATION_JSON).content(result).exchange();
    }

    private String routeOf(Cookie driver) {
        MvcTestResult answer = mvc.get().uri("/api/v1/driver/route").cookie(driver).exchange();
        assertThat(answer).hasStatusOk();
        return bodyOf(answer);
    }

    private String historyOf(String order) {
        return bodyOf(mvc.get().uri("/api/v1/orders/" + order + "/timeline").cookie(client).exchange());
    }

    private String statusOfOrder(String order) {
        return JsonPath.read(get("/api/v1/orders/" + order), "$.status");
    }

    private void setStatus(String order, String status) {
        jdbc.sql("UPDATE client_order SET status = :status WHERE id = :id::uuid").param("id", order)
                .param("status", status).update();
    }

    private int savedResults(String order) {
        return jdbc.sql("SELECT count(*) FROM order_event WHERE order_id = :id::uuid AND type LIKE 'order.deliver%'")
                .param("id", order).query(Integer.class).single();
    }

    private int eventsOf(String order) {
        return jdbc.sql("SELECT count(*) FROM order_event WHERE order_id = :id::uuid").param("id", order)
                .query(Integer.class).single();
    }
}
