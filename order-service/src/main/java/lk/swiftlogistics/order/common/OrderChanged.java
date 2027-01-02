package lk.swiftlogistics.order.common;

import java.util.UUID;

/**
 * Something about this order is new, for example its status or one of its steps.
 * It is a message inside this service. The code that publishes it does not know who listens.
 */
public record OrderChanged(UUID orderId) {
}
