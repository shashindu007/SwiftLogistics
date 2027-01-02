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
    /** One system refused the order, and it is cancelled everywhere. This is the last value, so it is final. */
    REJECTED;

    /** An order only moves forward. Events can arrive in the wrong order, and an old one must not move it back. */
    boolean canMoveTo(OrderStatus next) {
        return next.compareTo(this) > 0;
    }
}
