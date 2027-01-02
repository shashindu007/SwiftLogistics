package lk.swiftlogistics.order.live;

import java.util.UUID;

/**
 * A short message for the browser. It never has data of an order.
 *
 * @param name   what has changed, for example "order-changed"
 * @param id     the id of the changed thing
 * @param userId who gets the message. Operators always get it too
 */
record LiveMessage(String name, UUID id, UUID userId) {

    static final String ORDER_CHANGED = "order-changed";
    /** The sign of life. When it stays away, the browser knows that the connection is broken. */
    static final LiveMessage ALIVE = new LiveMessage("alive", null, null);
}
