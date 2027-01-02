package lk.swiftlogistics.simulator.ros;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import lk.swiftlogistics.simulator.SimulatorTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@SimulatorTest
class RosTest {

    private static final AtomicInteger LAST_NUMBER = new AtomicInteger(3000);

    @Autowired
    MockMvcTester mvc;

    @Test
    void theSameKeyTwiceAddsOneStop() {
        String order = newOrder();

        MvcTestResult first = add(order, order + "-ROS", 6.91, 79.85);
        MvcTestResult second = add(order, order + "-ROS", 6.91, 79.85);

        assertThat(first).hasStatus(HttpStatus.CREATED);
        assertThat(second).hasStatus(HttpStatus.CREATED);
        assertThat(stopId(first)).matches("STOP-\\d+").isEqualTo(stopId(second));
        assertThat(find(order)).containsExactly(stopId(first));
    }

    @Test
    void aKeyOrAnOrderCannotBeUsedForAnotherStop() {
        String order = newOrder();
        add(order, order + "-ROS", 6.91, 79.85);

        assertRefused(add(order, order + "-ROS", 7.5, 80.5), HttpStatus.CONFLICT, "KEY_USED_FOR_ANOTHER_STOP");
        assertRefused(add(order, "another-key-" + order, 6.91, 79.85), HttpStatus.CONFLICT, "ORDER_ALREADY_ADDED");
    }

    @Test
    void anAddressOutsideTheDeliveryAreaIsRefused() {
        String order = newOrder();

        assertRefused(add(order, order + "-ROS", 51.5, -0.12), HttpStatus.UNPROCESSABLE_CONTENT, "OUTSIDE_DELIVERY_AREA");
        assertThat(find(order)).isEmpty();
    }

    @Test
    void aStopCanBeRemovedTwice() {
        String order = newOrder();
        String stopId = stopId(add(order, order + "-ROS", 6.91, 79.85));

        for (int i = 0; i < 2; i++) {
            assertThat(mvc.delete().uri("/ros/v1/stops/" + stopId).header("X-Api-Key", "test-key"))
                    .hasStatus(HttpStatus.NO_CONTENT);
        }
        assertThat(find(order)).isEmpty();
    }

    @Test
    void routesArePlannedForTheAvailableVehicles() {
        String near = stopId(add(newOrder(), "key-" + newOrder(), 6.93, 79.87));
        String far = stopId(add(newOrder(), "key-" + newOrder(), 7.29, 80.63));

        MvcTestResult plan = plan("[{\"id\": \"VAN-1\", \"maxWeightGrams\": 50000}]", near, far);

        assertThat(plan).hasStatusOk();
        assertThat(plan).bodyJson().extractingPath("$.routes[0].vehicleId").isEqualTo("VAN-1");
        assertThat(JsonPath.<List<String>>read(bodyOf(plan), "$.routes[0].stopIds")).containsExactly(near, far);
        assertThat(JsonPath.<List<String>>read(bodyOf(plan), "$.notPlanned")).isEmpty();
    }

    @Test
    void aPlanWithoutVehiclesIsRefused() {
        assertThat(plan("[]", "STOP-0")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void theAnswerNamesAllUnknownStops() {
        String known = stopId(add(newOrder(), "key-" + newOrder(), 6.93, 79.87));

        MvcTestResult refused = plan("[{\"id\": \"VAN-1\", \"maxWeightGrams\": 5000}]", "STOP-0", known, "STOP-1", "STOP-0");

        assertRefused(refused, HttpStatus.NOT_FOUND, "UNKNOWN_STOP");
        assertThat(JsonPath.<List<String>>read(bodyOf(refused), "$.unknownStops")).containsExactly("STOP-0", "STOP-1");
    }

    /** The platform keeps the old numbers. A new stop with an old number would be a wrong delivery. */
    @Test
    void theNumbersStartWithTheTimeSoARestartNeverUsesAnOldNumber() {
        long oneHourAgo = System.currentTimeMillis() - 3_600_000;

        String stopId = stopId(add(newOrder(), "key-" + newOrder(), 6.93, 79.87));

        assertThat(Long.parseLong(stopId.substring("STOP-".length()))).isGreaterThan(oneHourAgo);
    }

    @Test
    void theApiKeyIsNeeded() {
        assertThat(mvc.get().uri("/ros/v1/stops?orderNumber=ORD-1")).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.get().uri("/ros/v1/stops?orderNumber=ORD-1").header("X-Api-Key", "wrong"))
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }

    // ---- helpers

    private String newOrder() {
        return "ORD-" + LAST_NUMBER.incrementAndGet();
    }

    private MvcTestResult add(String order, String key, double latitude, double longitude) {
        return mvc.post().uri("/ros/v1/stops").header("X-Api-Key", "test-key").header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"orderNumber": "%s", "address": "12 Galle Road", "weightGrams": 1200,
                         "position": {"latitude": %s, "longitude": %s}}
                        """.formatted(order, latitude, longitude)).exchange();
    }

    private List<String> find(String order) {
        MvcTestResult found = mvc.get().uri("/ros/v1/stops?orderNumber=" + order).header("X-Api-Key", "test-key").exchange();
        assertThat(found).hasStatusOk();
        return JsonPath.read(bodyOf(found), "$[*].stopId");
    }

    private MvcTestResult plan(String vehicles, String... stopIds) {
        return mvc.post().uri("/ros/v1/routes/optimise").header("X-Api-Key", "test-key")
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"start": {"latitude": 6.9271, "longitude": 79.8612}, "vehicles": %s, "stopIds": ["%s"]}
                        """.formatted(vehicles, String.join("\", \"", stopIds))).exchange();
    }

    private void assertRefused(MvcTestResult answer, HttpStatus status, String code) {
        assertThat(answer).hasStatus(status).bodyJson().extractingPath("$.code").isEqualTo(code);
    }

    private String stopId(MvcTestResult answer) {
        return JsonPath.read(bodyOf(answer), "$.stopId");
    }

    private String bodyOf(MvcTestResult answer) {
        return new String(answer.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }
}
