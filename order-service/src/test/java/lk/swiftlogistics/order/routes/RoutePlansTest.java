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
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@IntegrationTest
class RoutePlansTest extends RouteTestBase {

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

        String request = requestOf(planId);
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
        List<Future<MvcTestResult>> answers = new ArrayList<>();
        try (ExecutorService threads = Executors.newFixedThreadPool(5)) {
            for (String each : drivers) {
                answers.add(threads.submit(() -> {
                    start.await();
                    return plan(operator, TOMORROW, each);
                }));
            }
            start.countDown();
        }

        List<String> planned = new ArrayList<>();
        for (Future<MvcTestResult> each : answers) {
            MvcTestResult answer = each.get();
            // 409: the other plans have taken all orders.
            assertThat(answer.getResponse().getStatus()).isIn(202, 409);
            if (answer.getResponse().getStatus() == 202) {
                planned.addAll(JsonPath.<List<String>>read(requestOf(planned(answer)), "$.data.stopIds"));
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
}
