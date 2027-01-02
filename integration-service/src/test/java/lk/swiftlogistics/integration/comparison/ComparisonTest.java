package lk.swiftlogistics.integration.comparison;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import lk.swiftlogistics.integration.IntegrationTest;
import lk.swiftlogistics.integration.SimulatorProcess;
import lk.swiftlogistics.integration.saga.DeliveryOrder;
import lk.swiftlogistics.integration.saga.SagaStep;
import lk.swiftlogistics.integration.saga.Sagas;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@IntegrationTest
class ComparisonTest {

    private static final Duration LIMIT = Duration.ofSeconds(60);
    private static final AtomicInteger LAST_NUMBER = new AtomicInteger(70_000);

    @Autowired
    MockMvcTester mvc;
    @Autowired
    Sagas sagas;
    @Autowired
    List<SagaStep> steps;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    SimulatorProcess simulator;

    /** Each test compares only its own orders. */
    private OffsetDateTime since;

    @BeforeEach
    void waitUntilOneOrderWorks() {
        startAndWait(newOrder(6.9101), "CONFIRMED");
        since = jdbc.sql("SELECT clock_timestamp()").query(OffsetDateTime.class).single();
    }

    @AfterEach
    void repair() {
        steps.forEach(step -> simulator.turn(step.name(), "NORMAL"));
    }

    @Test
    void whenAllSystemsSayTheSameThereIsNoDifference() {
        startAndWait(newOrder(6.9101), "CONFIRMED");
        startAndWait(newOrder(6.9101), "CONFIRMED");
        startAndWait(newOrder(51.5), "REJECTED");

        assertThat(compare()).isEqualTo(Map.of("verdict", "NO_DIFFERENCES", "confirmed", 2, "rejected", 1,
                "notFinished", 0, "differences", List.of(), "couldNotAsk", List.of()));
    }

    // ---- differences

    @Test
    void aConfirmedOrderThatASystemLostIsFound() {
        DeliveryOrder order = startAndWait(newOrder(6.9101), "CONFIRMED");
        startAndWait(newOrder(6.9101), "CONFIRMED");
        step("ROS").undo(order);

        Map<String, Object> result = compare();

        assertThat(result).containsEntry("verdict", "DIFFERENCES").containsEntry("confirmed", 2);
        assertThat(result.get("differences")).isEqualTo(
                List.of(difference(order, "ROS", "The order is confirmed, but it is not active")));
    }

    @Test
    void anotherReferenceIsFound() {
        DeliveryOrder order = startAndWait(newOrder(6.9101), "CONFIRMED");
        String reference = step("CMS").find(order.orderNumber()).orElseThrow();
        jdbc.sql("UPDATE saga_step SET reference = 'CMS-1' WHERE order_id = :id AND step = 'CMS'")
                .param("id", order.orderId()).update();

        assertThat(compare().get("differences")).isEqualTo(
                List.of(difference(order, "CMS", "Our reference is CMS-1, but the order is active as " + reference)));
    }

    /** The CMS refused the order, so our saga never asked the WMS. But the WMS has it, for example after a mistake. */
    @Test
    void aRejectedOrderThatIsActiveSomewhereIsFound() {
        simulator.turn("CMS", "REFUSE");
        DeliveryOrder order = startAndWait(newOrder(6.9101), "REJECTED");
        String reference = step("WMS").execute(order);

        assertThat(compare().get("differences")).isEqualTo(
                List.of(difference(order, "WMS", "The order is rejected, but it is still active as " + reference)));
    }

    // ---- we do not know

    @Test
    void aSystemThatDoesNotAnswerIsNeverNoDifference() {
        DeliveryOrder order = startAndWait(newOrder(6.9101), "CONFIRMED");
        simulator.turn("WMS", "DOWN");

        assertThat(compare()).containsEntry("verdict", "UNKNOWN").containsEntry("couldNotAsk", List.of("WMS"))
                .containsEntry("differences", List.of());

        step("ROS").undo(order);
        assertThat(compare()).as("the other systems are still checked").containsEntry("verdict", "DIFFERENCES")
                .containsEntry("couldNotAsk", List.of("WMS"));
    }

    @Test
    void anOrderThatIsNotFinishedIsNotADifference() {
        simulator.turn("ROS", "DOWN");
        DeliveryOrder order = newOrder(6.9101);
        sagas.start(order);

        assertThat(compare()).containsEntry("verdict", "UNKNOWN").containsEntry("notFinished", 1)
                .containsEntry("differences", List.of());

        simulator.turn("ROS", "NORMAL");
        waitFor(order, "CONFIRMED");
        assertThat(compare()).containsEntry("verdict", "NO_DIFFERENCES").containsEntry("notFinished", 0);
    }

    // ---- the address

    @Test
    void theTimeIsRequired() {
        assertThat(mvc.get().uri("/actuator/comparison")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(mvc.get().uri("/actuator/comparison?since=yesterday")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    // ---- helpers

    private Map<String, Object> compare() {
        MvcTestResult answer = mvc.get().uri("/actuator/comparison?since={since}", since).exchange();
        assertThat(answer).hasStatusOk();
        return JsonPath.read(new String(answer.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8), "$");
    }

    private Map<String, String> difference(DeliveryOrder order, String system, String problem) {
        return Map.of("orderNumber", order.orderNumber(), "system", system, "problem", problem);
    }

    private DeliveryOrder startAndWait(DeliveryOrder order, String status) {
        sagas.start(order);
        waitFor(order, status);
        return order;
    }

    private void waitFor(DeliveryOrder order, String status) {
        await().atMost(LIMIT).until(() -> jdbc.sql("SELECT status FROM saga WHERE order_id = :id")
                .param("id", order.orderId()).query(String.class).single().equals(status));
    }

    private SagaStep step(String name) {
        return steps.stream().filter(step -> step.name().equals(name)).findFirst().orElseThrow();
    }

    /** The latitude 51.5 is in London, and the ROS refuses it. */
    private DeliveryOrder newOrder(double latitude) {
        return new DeliveryOrder(UUID.randomUUID(), "ORD-" + LAST_NUMBER.incrementAndGet(), UUID.randomUUID(),
                "Tea set", 2, 1200, "Nimal Perera", "12 Galle Road, Colombo 03", latitude, 79.8508);
    }
}
