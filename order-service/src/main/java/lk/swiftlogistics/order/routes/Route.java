package lk.swiftlogistics.order.routes;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lk.swiftlogistics.order.orders.OrderStatus;
import lk.swiftlogistics.order.orders.Priority;

/** What one driver delivers on one day. planningSince is filled only while the ROS plans this route. */
record Route(UUID id, Instant planningSince, UUID driverId, String driverName, long maxWeightGrams,
             long distanceMeters, List<Stop> stops) {

    /** finishedAt is empty until the driver was there. */
    record Stop(@JsonIgnore UUID routeId, UUID orderId, String orderNumber, String address, double latitude,
                double longitude, int weightGrams, Priority priority, OrderStatus status, Instant finishedAt) {
    }
}
