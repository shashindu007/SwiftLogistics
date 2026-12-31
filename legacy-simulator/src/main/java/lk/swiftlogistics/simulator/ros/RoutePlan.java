package lk.swiftlogistics.simulator.ros;

import java.util.List;

/** The answer of the route planning. The stops of a route are in the order of the delivery. */
record RoutePlan(List<Route> routes, List<String> notPlanned) {

    record Route(String vehicleId, List<String> stopIds, long weightGrams, long distanceMeters) {
    }
}
