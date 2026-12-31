package lk.swiftlogistics.order.orders;

import java.util.UUID;

/**
 * The data of the event order.received. The contract is in contracts/events.
 * It does not reuse Order, because a change in the API must not change the event.
 */
record OrderReceived(
        String orderNumber,
        UUID clientId,
        String product,
        int quantity,
        int weightGrams,
        String recipientName,
        String address,
        double latitude,
        double longitude,
        Priority priority,
        String note) {

    static final String TYPE = "order.received";

    static OrderReceived from(Order order, UUID clientId) {
        return new OrderReceived(order.orderNumber(), clientId, order.product(), order.quantity(), order.weightGrams(),
                order.recipientName(), order.address(), order.latitude(), order.longitude(),
                order.priority(), order.note());
    }
}
