package lk.swiftlogistics.order.orders;

import java.time.Instant;

/** One line in the history of an order: since when it has this status. Only DELIVERY_FAILED has a reason. */
record TimelineEntry(OrderStatus status, Instant at, DeliveryFailure reason) {
}
