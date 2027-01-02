package lk.swiftlogistics.order.orders;

/** The way of an order. The values are in the order in which they happen. */
public enum OrderStatus {

    /** The order is saved. */
    RECEIVED,
    /** The CMS, the WMS and the ROS are getting the order. */
    PROCESSING,
    /** All three systems have the order. */
    CONFIRMED,
    /** The warehouse has packed it. */
    READY,
    /** It is on the vehicle. */
    OUT_FOR_DELIVERY,
    /** The recipient has it. */
    DELIVERED,
    /** The driver was there, but could not deliver it. */
    DELIVERY_FAILED,
    /** One system refused the order, and it is cancelled everywhere. */
    REJECTED;

    private boolean isFinal() {
        return this == DELIVERED || this == DELIVERY_FAILED || this == REJECTED;
    }

    /**
     * An order only moves forward, and a final status never changes.
     * Events can arrive in the wrong order, and an old one must not move the order back.
     */
    boolean canMoveTo(OrderStatus next) {
        return !isFinal() && next.compareTo(this) > 0;
    }
}
