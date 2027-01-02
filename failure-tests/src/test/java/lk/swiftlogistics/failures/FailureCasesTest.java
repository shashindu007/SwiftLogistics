package lk.swiftlogistics.failures;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import lk.swiftlogistics.failures.User.Answer;
import org.awaitility.core.ThrowingRunnable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

/**
 * Breaks the whole platform in nine ways. F1 to F9 are the failure cases of the project.
 * After every test, no order may be lost, doubled or still active after a refusal.
 */
@TestMethodOrder(MethodOrderer.MethodName.class)
class FailureCasesTest {

    private static final Duration LIMIT = Duration.ofMinutes(2);
    private static final Platform platform = new Platform();
    private static User operator;

    @BeforeAll
    static void startThePlatform() {
        platform.start();
        operator = platform.operator();
    }

    // ---- another system has a problem

    @Test
    void f1_ordersWaitWhileTheWmsIsDown() {
        User client = platform.newClient();
        int packagesBefore = platform.activeOrders("WMS").size();
        platform.turn("WMS", "DOWN");

        List<String> orders = submit(client, 100);
        waitUntil(() -> assertThat(waitingOrders()).isEqualTo(100));
        platform.turn("WMS", "NORMAL");

        waitUntilConfirmed(client, orders);
        assertThat(platform.activeOrders("WMS")).hasSize(packagesBefore + 100);
    }

    @Test
    void f2_aLostAnswerDoesNotCreateASecondPackage() {
        User client = platform.newClient();
        int packagesBefore = platform.activeOrders("WMS").size();
        platform.turn("WMS", "LOSE_ANSWER");

        List<String> orders = submit(client, 1);
        waitUntil(() -> assertThat(attempts(orders.getFirst(), "WMS")).isGreaterThanOrEqualTo(2));
        assertThat(platform.activeOrders("WMS")).as("the WMS has it, but we do not know").hasSize(packagesBefore + 1);
        platform.turn("WMS", "NORMAL");

        waitUntilConfirmed(client, orders);
        assertThat(platform.activeOrders("WMS")).hasSize(packagesBefore + 1);
    }

    // ---- our own parts have a problem

    @Test
    void f3_afterACrashTheWorkContinues() {
        User client = platform.newClient();
        List<Integer> before = Platform.SYSTEMS.stream().map(each -> platform.activeOrders(each).size()).toList();
        platform.turn("ROS", "DOWN");
        List<String> orders = submit(client, 20);
        waitUntil(() -> assertThat(waitingOrders()).isEqualTo(20));

        platform.killIntegrationService();
        platform.turn("ROS", "NORMAL");
        platform.startIntegrationService();

        waitUntilConfirmed(client, orders);
        for (int i = 0; i < before.size(); i++) {
            assertThat(platform.activeOrders(Platform.SYSTEMS.get(i))).hasSize(before.get(i) + 20);
        }
    }

    @Test
    void f4_clientsCanOrderWhileRabbitMqIsDown() {
        User client = platform.newClient();
        platform.stopRabbitMq();

        List<String> orders = submit(client, 5);
        assertThat(orders).allSatisfy(order -> assertThat(statusOf(client, order)).isEqualTo("RECEIVED"));
        platform.startRabbitMq();

        waitUntilConfirmed(client, orders);
    }

    // ---- a system refuses an order

    @Test
    void f5_aRefusedOrderIsCancelledEverywhere() {
        User client = platform.newClient();

        Answer london = client.submit(newKey(), 51.5, -0.12);

        assertThat(london.status()).isEqualTo(202);
        waitUntil(() -> assertThat(statusOf(client, london.read("$.id"))).isEqualTo("REJECTED"));
        assertThat(client.get("/orders/" + london.read("$.id")).<String>read("$.rejectionReason"))
                .isEqualTo("The address is outside the delivery area");
        for (String system : Platform.SYSTEMS) {
            assertThat(platform.activeOrders(system)).as(system).doesNotContain(london.<String>read("$.orderNumber"));
        }
    }

    @Test
    void f6_anOperatorHelpsWhenAnUndoFails() {
        User client = platform.newClient();
        platform.turn("ROS", "DOWN");
        String order = submit(client, 1).getFirst();
        waitUntil(() -> assertThat(stepStatus(order, "ROS")).isEqualTo("WAITING"));

        // The CMS and the WMS have the order. Now the ROS refuses it, and the WMS cannot cancel it.
        platform.turn("WMS", "DOWN");
        platform.turn("ROS", "REFUSE");
        waitUntil(() -> assertThat(stepStatus(order, "WMS")).isEqualTo("NEEDS_ATTENTION"));
        assertThat(statusOf(client, order)).as("the client sees no details").isEqualTo("PROCESSING");

        platform.turn("WMS", "NORMAL");
        assertThat(operator.post("/sagas/" + order + "/retry").status()).isEqualTo(202);

        waitUntil(() -> assertThat(statusOf(client, order)).isEqualTo("REJECTED"));
    }

    // ---- problems with messages

    /** As after a crash between "the event is sent" and "the event is marked as sent". */
    @Test
    void f7_theSameEventTwiceChangesNothing() {
        User client = platform.newClient();
        String order = submit(client, 1).getFirst();
        waitUntil(() -> assertThat(statusOf(client, order)).isEqualTo("READY"));
        String sagaBefore = operator.get("/sagas/" + order).body();

        sendEventsAgain("orders", order);
        sendEventsAgain("orders", order);
        sendEventsAgain("integration", order);

        // The events of a new order come after the old ones. So when it is ready, the old ones are handled.
        String newOrder = submit(client, 1).getFirst();
        waitUntil(() -> assertThat(statusOf(client, newOrder)).isEqualTo("READY"));
        assertThat(statusOf(client, order)).isEqualTo("READY");
        assertThat(operator.get("/sagas/" + order).body()).as("no step ran again").isEqualTo(sagaBefore);
    }

    @Test
    void f8_aBrokenMessageDoesNotStopOtherOrders() {
        User client = platform.newClient();
        String first = submit(client, 1).getFirst();
        platform.sql("orders", "INSERT INTO outbox (event_id, order_id, type, payload) "
                + "VALUES (gen_random_uuid(), '" + first + "', 'order.received', 'broken')");

        List<String> next = submit(client, 1);

        waitUntilConfirmed(client, next);
        waitUntil(() -> assertThat(openDeadLetters()).isEqualTo(1));
        Answer letters = operator.get("/dead-letters");
        assertThat(letters.<String>read("$.items[0].content")).isEqualTo("broken");
        assertThat(letters.<String>read("$.items[0].queue")).isEqualTo("integration.order-received");
        assertThat(operator.post("/dead-letters/" + letters.read("$.items[0].id") + "/close").status()).isEqualTo(204);
    }

    // ---- our databases are down

    @Test
    void f9a_withoutItsDatabaseThePlatformAcceptsNoOrder() {
        User client = platform.newClient();
        String key = newKey();
        platform.closeDatabase("orders");

        // The first request can still get an open connection that breaks. The second one gets no connection at all.
        assertThat(client.submit(key, 6.9101, 79.8508).status()).isEqualTo(503);
        assertThat(client.submit(key, 6.9101, 79.8508).status()).isEqualTo(503);
        platform.openDatabase("orders");

        waitUntil(() -> assertThat(client.submit(key, 6.9101, 79.8508).status()).isEqualTo(202));
        assertThat(client.submit(key, 6.9101, 79.8508).status()).as("the same key once more").isEqualTo(202);
        assertThat(client.get("/orders").<Integer>read("$.total")).isEqualTo(1);
    }

    /**
     * A failed try needs 1 second for the connection and 2 seconds of waiting. RabbitMQ allows 21 tries, so about
     * 63 seconds. A listener that gives the event back after each failure would lose it in this time.
     */
    @Test
    void f9b_aLongFailureOfTheSecondDatabaseStopsNoGoodOrder() {
        User client = platform.newClient();
        platform.closeDatabase("integration");

        List<String> orders = submit(client, 1);
        await().during(Duration.ofSeconds(70)).atMost(LIMIT).pollInterval(Duration.ofSeconds(1))
                .until(() -> openDeadLetters() == 0);
        platform.openDatabase("integration");

        waitUntilConfirmed(client, orders);
    }

    // ---- after every test

    /** Two independent views: what integration-service thinks, and what the clients see. */
    @AfterEach
    void noOrderIsLostOrDoubled() {
        platform.repair();
        waitUntil(() -> assertThat(allOrders("$.items[*].status")).doesNotContain("RECEIVED", "PROCESSING"));

        // It is UNKNOWN until the connection to the WMS is open again.
        waitUntil(() -> assertThat(platform.comparison()).containsEntry("verdict", "NO_DIFFERENCES"));
        List<String> confirmed = allOrders("$.items[?(@.status != 'REJECTED')].orderNumber");
        for (String system : Platform.SYSTEMS) {
            assertThat(platform.activeOrders(system)).as(system).containsExactlyInAnyOrderElementsOf(confirmed);
        }
        assertThat(openDeadLetters()).isZero();
    }

    // ---- helpers

    private static void waitUntil(ThrowingRunnable check) {
        await().atMost(LIMIT).untilAsserted(check);
    }

    private static String newKey() {
        return UUID.randomUUID().toString();
    }

    /** Every order must get a 202. Returns the ids. */
    private List<String> submit(User client, int count) {
        return Stream.generate(() -> client.submit(newKey(), 6.9101, 79.8508))
                .limit(count)
                .peek(answer -> assertThat(answer.status()).as(answer.body()).isEqualTo(202))
                .map(answer -> answer.<String>read("$.id"))
                .toList();
    }

    private String statusOf(User client, String order) {
        return client.get("/orders/" + order).read("$.status");
    }

    /** After the confirmation, the warehouse packs the order, and it is READY. */
    private void waitUntilConfirmed(User client, List<String> orders) {
        for (String order : orders) {
            waitUntil(() -> assertThat(statusOf(client, order)).isIn("CONFIRMED", "READY"));
        }
    }

    private int waitingOrders() {
        return operator.get("/sagas?status=WAITING").read("$.total");
    }

    private String stepStatus(String order, String system) {
        return this.<String>step(order, system, "status").getFirst();
    }

    private int attempts(String order, String system) {
        return this.<Integer>step(order, system, "attempts").getFirst();
    }

    private <T> List<T> step(String order, String system, String field) {
        List<T> values = operator.get("/sagas/" + order).read("$.steps[?(@.step == '" + system + "')]." + field);
        assertThat(values).as("the operator sees no step " + system + " yet").hasSize(1);
        return values;
    }

    private int openDeadLetters() {
        return operator.get("/dead-letters").read("$.total");
    }

    /** One value of each order of all clients, from all pages. */
    private List<String> allOrders(String path) {
        List<String> values = new ArrayList<>();
        int total = operator.get("/orders").read("$.total");
        for (int page = 0; page * 50 < total; page++) {
            values.addAll(operator.get("/orders?size=50&page=" + page).read(path));
        }
        return values;
    }

    private void sendEventsAgain(String database, String order) {
        platform.sql(database, "UPDATE outbox SET sent_at = NULL WHERE order_id = '" + order + "'");
        waitUntil(() -> assertThat(platform.sql(database, "SELECT count(*) FROM outbox WHERE sent_at IS NULL"))
                .isEqualTo("0"));
    }
}
