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
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@IntegrationTest
class UrgentOrdersTest extends RouteTestBase {

    @Test
    void theNewOrderIsOnTheRouteAndFinishedStopsDoNotMove() throws IOException {
        String first = readyOrder("NORMAL");
        String second = readyOrder("NORMAL");
        String third = readyOrder("NORMAL");
        String route = plannedRoute(driver, first, second, third);
        finishStop(first);
        jdbc.sql("UPDATE client_order SET latitude = 7.1 WHERE id = :id::uuid").param("id", first).update();
        String urgent = readyOrder("HIGH");

        String planId = planned(add(operator, route, urgent));

        String request = requestOf(planId);
        assertThat(problemsWithTheContract(request)).isEmpty();
        assertThat(JsonPath.<List<String>>read(request, "$.data.stopIds"))
                .as("only open stops").containsExactly(stopOf(second), stopOf(third), stopOf(urgent));
        assertThat(JsonPath.<Double>read(request, "$.data.start.latitude")).as("the last finished stop").isEqualTo(7.1);
        assertThat(JsonPath.<List<String>>read(get(ROUTES + "?day=" + TOMORROW),
                "$.routes[?(@.id == '" + route + "')].planningSince")).hasSize(1);

        // The driver works on while the ROS is planning.
        finishStop(second);
        answer(plannedEvent(planId, route, List.of(stopOf(urgent), stopOf(third), stopOf(second)), List.of(), List.of()));

        waitForStatus(planId, "PLANNED");
        assertThat(ordersOn(driver)).containsExactly(first, second, urgent, third);
        assertThat(waitingOrders(false)).isEmpty();
    }

    /** The ROS can also leave out an old stop and take the new one. Then the driver would lose an order. */
    @Test
    void whenAnythingDoesNotFitTheRouteStaysAsItWas() throws IOException {
        String first = readyOrder("NORMAL");
        String second = readyOrder("NORMAL");
        String route = plannedRoute(driver, first, second);
        String heavy = readyOrder("HIGH");
        String planId = planned(add(operator, route, heavy));

        answer(plannedEvent(planId, route, List.of(stopOf(heavy), stopOf(first)), List.of(stopOf(second)), List.of()));

        waitForStatus(planId, "FAILED");
        assertThat(problemOf(planId)).contains("cannot carry");
        assertThat(ordersOn(driver)).containsExactly(first, second);
        assertThat(waitingOrders(false)).as("waits again").containsExactly(heavy);
    }

    @Test
    void anOrderThatTheRosDoesNotKnowGetsTheMark() throws IOException {
        String first = readyOrder("NORMAL");
        String route = plannedRoute(driver, first);
        String unknown = readyOrder("HIGH");
        String planId = planned(add(operator, route, unknown));

        answer(plannedEvent(planId, route, List.of(stopOf(first)), List.of(), List.of(stopOf(unknown))));

        waitForStatus(planId, "FAILED");
        assertThat(ordersOn(driver)).containsExactly(first);
        assertThat(waitingOrders(true)).contains(unknown).doesNotContain(first);
    }

    @Test
    void oneRouteIsPlannedOnlyOnceAtTheSameTime() throws Exception {
        String route = plannedRoute(driver, readyOrder("NORMAL"));
        List<String> urgent = List.of(readyOrder("HIGH"), readyOrder("HIGH"));

        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> answers = new ArrayList<>();
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            for (String order : urgent) {
                answers.add(threads.submit(() -> {
                    start.await();
                    return add(operator, route, order).getResponse().getStatus();
                }));
            }
            start.countDown();
        }

        assertThat(List.of(answers.get(0).get(), answers.get(1).get())).containsExactlyInAnyOrder(202, 409);
        assertThat(waitingOrders(false)).as("the other one can be sent again").hasSize(1);
    }

    @Test
    void anOrderOrARouteThatCannotChangeGives409() throws IOException {
        String first = readyOrder("NORMAL");
        String route = plannedRoute(driver, first);
        String urgent = readyOrder("HIGH");

        assertThat(add(operator, route, first)).as("already on a route").hasStatus(HttpStatus.CONFLICT);
        assertThat(add(operator, route, newOrder("HIGH"))).as("not packed").hasStatus(HttpStatus.CONFLICT);
        assertThat(add(operator, UUID.randomUUID().toString(), urgent)).hasStatus(HttpStatus.NOT_FOUND);
        finishStop(first);
        assertThat(add(operator, route, urgent)).as("nothing is open").hasStatus(HttpStatus.CONFLICT);
        jdbc.sql("UPDATE route_stop SET finished_at = NULL WHERE order_id = :id::uuid").param("id", first).update();
        jdbc.sql("UPDATE route SET day = day - 2 WHERE id = :id::uuid").param("id", route).update();
        assertThat(add(operator, route, urgent)).as("yesterday").hasStatus(HttpStatus.CONFLICT);
        assertThat(waitingOrders(false)).containsExactly(urgent);
    }

    // ---- another driver

    @Test
    void aRouteCanGetAnotherDriverBeforeTheFirstStop() throws IOException {
        String first = readyOrder("NORMAL");
        String route = plannedRoute(driver, first);
        String other = idOf(users.newDriver());

        assertThat(changeDriver(operator, route, idOf(client))).as("not a driver").hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(changeDriver(operator, route, other)).hasStatus(HttpStatus.NO_CONTENT);

        assertThat(ordersOn(other)).containsExactly(first);
        assertThat(routesOf(driver)).isEmpty();
        finishStop(first);
        assertThat(changeDriver(operator, route, driver)).as("the work has begun").hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void aDriverNeverGetsASecondRouteForTheSameDay() throws IOException {
        String route = plannedRoute(driver, readyOrder("NORMAL"));
        String other = idOf(users.newDriver());
        String order = readyOrder("NORMAL");
        plannedRoute(other, order);

        assertThat(changeDriver(operator, route, other)).hasStatus(HttpStatus.CONFLICT);

        assertThat(ordersOn(other)).containsExactly(order);
        assertThat(routesOf(driver)).containsExactly(route);
    }

    @Test
    void onlyAnOperatorCanChangeARoute() {
        String any = UUID.randomUUID().toString();
        for (Cookie user : List.of(client, users.newDriver())) {
            assertThat(add(user, any, any)).hasStatus(HttpStatus.FORBIDDEN);
            assertThat(changeDriver(user, any, any)).hasStatus(HttpStatus.FORBIDDEN);
        }
    }

    // ---- helpers

    private MvcTestResult add(Cookie user, String route, String order) {
        return mvc.post().uri(ROUTES + "/" + route + "/stops").cookie(user).contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderId\": \"" + order + "\"}").exchange();
    }

    private MvcTestResult changeDriver(Cookie user, String route, String newDriver) {
        return mvc.put().uri(ROUTES + "/" + route + "/driver").cookie(user).contentType(MediaType.APPLICATION_JSON)
                .content("{\"driverId\": \"" + newDriver + "\"}").exchange();
    }

    /** Only on the route. The real request of a driver is in DriverRouteTest. */
    private void finishStop(String order) {
        jdbc.sql("UPDATE route_stop SET finished_at = clock_timestamp() WHERE order_id = :id::uuid").param("id", order)
                .update();
    }
}
