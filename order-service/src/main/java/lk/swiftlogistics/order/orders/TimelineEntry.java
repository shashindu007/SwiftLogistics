package lk.swiftlogistics.order.orders;

import java.time.Instant;

/** One line in the history of an order: since when it has this status. */
record TimelineEntry(OrderStatus status, Instant at) {
}
