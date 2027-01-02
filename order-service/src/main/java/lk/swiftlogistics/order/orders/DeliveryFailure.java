package lk.swiftlogistics.order.orders;

/** Why a driver could not deliver an order. */
public enum DeliveryFailure {

    RECIPIENT_NOT_AVAILABLE,
    WRONG_ADDRESS,
    REFUSED_BY_RECIPIENT,
    DAMAGED,
    OTHER
}
