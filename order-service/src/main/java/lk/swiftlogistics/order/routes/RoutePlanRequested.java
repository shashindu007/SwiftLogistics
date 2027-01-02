package lk.swiftlogistics.order.routes;

import java.util.List;
import java.util.UUID;

/** The data of the event route.plan.requested. The contract is in contracts/events. */
record RoutePlanRequested(UUID planId, Start start, List<Vehicle> vehicles, List<String> stopIds) {

    static final String TYPE = "route.plan.requested";

    record Start(double latitude, double longitude) {
    }

    /** The id of the vehicle is the id of our route. So we know the route when the answer comes. */
    record Vehicle(UUID id, long maxWeightGrams) {
    }
}
