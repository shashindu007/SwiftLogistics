package lk.swiftlogistics.order.live;

import java.util.UUID;

/**
 * A short message for the browser. It never has data of an order.
 *
 * @param name   what has changed, for example "order-changed"
 * @param id     the id of the changed thing, or null
 * @param userId who gets the message, or null. Operators always get it
 */
record LiveMessage(String name, UUID id, UUID userId) {

    static final String ORDER_CHANGED = "order-changed";
    static final String ROUTE_CHANGED = "route-changed";
    /** Only for operators, so it has no user. */
    static final LiveMessage DEAD_LETTERS_CHANGED = new LiveMessage("dead-letters-changed", null, null);
    /** The sign of life. When it stays away, the browser knows that the connection is broken. */
    static final LiveMessage ALIVE = new LiveMessage("alive", null, null);
}
