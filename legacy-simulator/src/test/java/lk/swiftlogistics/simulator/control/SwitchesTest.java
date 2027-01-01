package lk.swiftlogistics.simulator.control;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import lk.swiftlogistics.simulator.SimulatorTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** Breaks the ROS in every way. CmsTest and WmsServerTest break the other two systems. */
@SimulatorTest
class SwitchesTest {

    private static final AtomicInteger LAST_NUMBER = new AtomicInteger(4000);

    @Autowired
    MockMvcTester mvc;

    @AfterEach
    void repair() {
        turn("ROS", "NORMAL");
    }

    @Test
    void aSwitchBreaksOnlyItsOwnSystem() {
        assertThat(turn("ROS", "DOWN")).hasStatusOk().bodyJson()
                .isStrictlyEqualTo("{\"CMS\": \"NORMAL\", \"WMS\": \"NORMAL\", \"ROS\": \"DOWN\"}");

        assertThat(find("ORD-1")).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);

        turn("ROS", "NORMAL");
        assertThat(find("ORD-1")).hasStatusOk();
    }

    @Test
    void aSlowSystemStillWorks() {
        turn("ROS", "SLOW");
        Instant start = Instant.now();

        assertThat(add(newOrder())).hasStatus(HttpStatus.CREATED);

        assertThat(Duration.between(start, Instant.now())).isGreaterThanOrEqualTo(Duration.ofSeconds(1));
    }

    @Test
    void aSystemThatRefusesSaysNoOnlyToNewOrders() {
        String known = newOrder();
        add(known);
        turn("ROS", "REFUSE");

        assertThat(add(newOrder())).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
                .bodyJson().extractingPath("$.code").isEqualTo("NOT_ACCEPTED");
        assertThat(find(known)).hasStatusOk().bodyText().contains(known);
    }

    @Test
    void whenTheAnswerIsLostTheWorkIsStillDone() {
        String order = newOrder();
        turn("ROS", "LOSE_ANSWER");

        assertThat(add(order)).hasStatus(HttpStatus.GATEWAY_TIMEOUT).bodyText().isEmpty();

        turn("ROS", "NORMAL");
        assertThat(find(order)).hasStatusOk().bodyText().contains(order);
    }

    @Test
    void theComparisonSeesOnlyActiveStopsAlsoWhileTheRosIsDown() {
        String active = newOrder();
        String removed = newOrder();
        add(active);
        add(removed);
        String stopId = JsonPath.read(new String(find(removed).getResponse().getContentAsByteArray()), "$[0].stopId");
        mvc.delete().uri("/ros/v1/stops/" + stopId).header("X-Api-Key", "test-key").exchange();
        turn("ROS", "DOWN");

        assertThat(mvc.get().uri("/simulator/orders/ROS")).hasStatusOk().bodyJson().extractingPath("$").asArray()
                .containsOnlyOnce(active).doesNotContain(removed);
        assertThat(mvc.get().uri("/simulator/orders/SAP")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void anUnknownSystemOrModeIsRefused() {
        assertThat(turn("SAP", "DOWN")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(turn("ROS", "TIRED")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    // ---- helpers

    private String newOrder() {
        return "ORD-" + LAST_NUMBER.incrementAndGet();
    }

    private MvcTestResult turn(String system, String mode) {
        return mvc.put().uri("/simulator/switches/" + system + "/" + mode).exchange();
    }

    private MvcTestResult find(String order) {
        return mvc.get().uri("/ros/v1/stops?orderNumber=" + order).header("X-Api-Key", "test-key").exchange();
    }

    private MvcTestResult add(String order) {
        return mvc.post().uri("/ros/v1/stops").header("X-Api-Key", "test-key").header("Idempotency-Key", order)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"orderNumber": "%s", "address": "12 Galle Road", "weightGrams": 1200,
                         "position": {"latitude": 6.91, "longitude": 79.85}}
                        """.formatted(order)).exchange();
    }
}
