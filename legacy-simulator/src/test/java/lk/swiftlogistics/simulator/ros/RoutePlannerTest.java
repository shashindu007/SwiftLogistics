package lk.swiftlogistics.simulator.ros;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assertions.assertTimeout;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RoutePlannerTest {

    private static final Position COLOMBO = new Position(6.9271, 79.8612);
    private static final Position KANDY = new Position(7.2906, 80.6337);
    private static final long NO_LIMIT = 1_000_000_000;

    private final RoutePlanner planner = new RoutePlanner();

    @Test
    void theDistanceFromColomboToKandyIsAbout94Kilometers() {
        assertThat(COLOMBO.distanceTo(KANDY)).isCloseTo(94_000, within(1_000.0));
        assertThat(COLOMBO.distanceTo(COLOMBO)).isZero();
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4, 5})
    void everyStopIsPlannedOnceAndNoVehicleIsTooHeavy(int seed) {
        List<Stop> stops = randomStops(60, seed);
        List<Vehicle> vehicles = List.of(new Vehicle("A", 30_000L), new Vehicle("B", 60_000L), new Vehicle("C", 20_000L));

        RoutePlan plan = planner.plan(COLOMBO, vehicles, stops);

        List<String> all = new ArrayList<>(plan.notPlanned());
        plan.routes().forEach(route -> all.addAll(route.stopIds()));
        assertThat(all).containsExactlyInAnyOrderElementsOf(stops.stream().map(Stop::stopId).toList());
        for (RoutePlan.Route route : plan.routes()) {
            Vehicle vehicle = vehicles.stream().filter(each -> each.id().equals(route.vehicleId())).findFirst().orElseThrow();
            assertThat(route.weightGrams()).isLessThanOrEqualTo(vehicle.maxWeightGrams());
        }
    }

    @Test
    void theVehiclesShareTheWork() {
        RoutePlan plan = planner.plan(COLOMBO, List.of(new Vehicle("A", NO_LIMIT), new Vehicle("B", NO_LIMIT)),
                randomStops(20, 7));

        assertThat(plan.routes()).extracting(route -> route.stopIds().size()).containsExactly(10, 10);
    }

    @Test
    void aStopThatFitsInNoVehicleIsNotPlanned() {
        Stop heavy = stop("heavy", 6.95, 79.9, 5_000);

        RoutePlan plan = planner.plan(COLOMBO, List.of(new Vehicle("A", 4_999L)), List.of(heavy));

        assertThat(plan.routes()).isEmpty();
        assertThat(plan.notPlanned()).containsExactly("heavy");
    }

    /** The largest request that the contract allows. Clients wait only a few seconds for the answer. */
    @Test
    void aThousandStopsForOneVehicleArePlannedInTime() {
        List<Stop> stops = randomStops(1_000, 3);

        RoutePlan plan = assertTimeout(Duration.ofSeconds(3),
                () -> planner.plan(COLOMBO, List.of(new Vehicle("A", NO_LIMIT)), stops));

        assertThat(plan.routes().getFirst().stopIds()).hasSize(1_000);
    }

    // ---- 2-opt

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4, 5})
    void removingCrossingsNeverMakesARouteLonger(int seed) {
        RoutePlanner.Tour tour = new RoutePlanner.Tour(COLOMBO, new Vehicle("A", NO_LIMIT));
        randomStops(40, seed).forEach(tour::add);
        double before = tour.distance();

        tour.removeCrossings();

        // Random stops have many crossings, so the route gets much shorter.
        assertThat(tour.distance()).isLessThan(before * 0.6);
        assertThat(tour.stops).hasSize(40).doesNotHaveDuplicates();
    }

    @Test
    void aCrossingIsRemoved() {
        RoutePlanner.Tour tour = new RoutePlanner.Tour(new Position(7.0, 80.0), new Vehicle("A", NO_LIMIT));
        tour.add(stop("3", 7.0, 80.3, 1));
        tour.add(stop("2", 7.0, 80.2, 1));
        tour.add(stop("1", 7.0, 80.1, 1));
        tour.add(stop("4", 7.0, 80.4, 1));

        tour.removeCrossings();

        assertThat(tour.stops).extracting(Stop::stopId).containsExactly("1", "2", "3", "4");
    }

    // ---- helpers

    private Stop stop(String id, double latitude, double longitude, int weightGrams) {
        return new Stop(id, new Stop.Content("ORD-" + id, "Somewhere", new Position(latitude, longitude), weightGrams));
    }

    /** The same seed always gives the same stops, so a test never fails by chance. */
    private List<Stop> randomStops(int count, int seed) {
        Random random = new Random(seed);
        List<Stop> stops = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            stops.add(stop("STOP-" + i, 6.8 + random.nextDouble() * 0.4, 79.86 + random.nextDouble() * 0.4,
                    500 + random.nextInt(5_000)));
        }
        return stops;
    }
}
