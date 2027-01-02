package lk.swiftlogistics.integration.routes;

import java.util.List;

/**
 * The answer of the ROS. Every stop of the request is in one route, in notPlanned because it fits in no vehicle,
 * or in unknownStops because the ROS does not know it.
 */
public record PlannedRoutes(List<Route> routes, List<String> notPlanned, List<String> unknownStops) {

    public record Route(String vehicleId, List<String> stopIds, long distanceMeters) {
    }
}
