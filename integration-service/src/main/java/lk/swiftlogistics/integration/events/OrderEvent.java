package lk.swiftlogistics.integration.events;

/** Every event that we read belongs to one order. {@link EventReader} writes its number into the log. */
interface OrderEvent {

    String orderNumber();
}
