package lk.swiftlogistics.order.routes;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.List;
import java.util.UUID;
import lk.swiftlogistics.order.orders.OrderStatus;
import lk.swiftlogistics.order.orders.Priority;

/** What one driver delivers on one day. It has no stops while its plan is open. */
record Route(UUID id, UUID planId, RoutePlan.Status planStatus, UUID driverId, String driverName,
             long maxWeightGrams, long distanceMeters, List<Stop> stops) {

    record Stop(@JsonIgnore UUID routeId, UUID orderId, String orderNumber, String address, double latitude,
                double longitude, int weightGrams, Priority priority, OrderStatus status) {
    }
}
