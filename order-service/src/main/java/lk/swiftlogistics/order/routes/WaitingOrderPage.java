package lk.swiftlogistics.order.routes;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lk.swiftlogistics.order.orders.Priority;

/** One page of packed orders that are on no route. The total counts all pages. */
record WaitingOrderPage(List<WaitingOrder> items, int page, int size, long total) {

    /** The problem is filled only when the order cannot be planned. */
    record WaitingOrder(UUID orderId, String orderNumber, String address, double latitude, double longitude,
                        int weightGrams, Priority priority, Instant createdAt, String problem) {
    }
}
