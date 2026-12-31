package lk.swiftlogistics.order.orders;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** An event from integration-service. It has only the fields that we need. The contracts are in contracts/events. */
record IntegrationEvent(
        @NotNull UUID eventId,
        @NotNull String type,
        @NotNull UUID orderId,
        @NotNull Integer sequence,
        @NotNull Instant occurredAt,
        @NotNull Data data) {

    static final String STEP_CHANGED = "saga.step.changed";
    static final String ORDER_CONFIRMED = "order.confirmed";
    static final String ORDER_REJECTED = "order.rejected";
    static final String PACKAGE_CHANGED = "package.status.changed";

    /** Each type of event fills only some of these fields. */
    record Data(String status, Map<String, String> references, String reason) {
    }

    /** Finds content that we cannot use, before we change anything. */
    void check() {
        orderStatus();
        if (type.equals(ORDER_CONFIRMED)
                && (data.references == null || !data.references.keySet().containsAll(Set.of("CMS", "WMS", "ROS")))) {
            throw new IllegalArgumentException("A reference is missing");
        }
        if (type.equals(ORDER_REJECTED) && (data.reason == null || data.reason.isBlank())) {
            throw new IllegalArgumentException("The reason is missing");
        }
    }

    /** The status that an order has after this event. */
    OrderStatus orderStatus() {
        return switch (type) {
            case STEP_CHANGED -> OrderStatus.PROCESSING;
            case ORDER_CONFIRMED -> OrderStatus.CONFIRMED;
            case ORDER_REJECTED -> OrderStatus.REJECTED;
            case PACKAGE_CHANGED -> switch (data.status) {
                case "READY" -> OrderStatus.READY;
                case "LOADED" -> OrderStatus.OUT_FOR_DELIVERY;
                case null, default -> throw new IllegalArgumentException("Unknown package status " + data.status);
            };
            default -> throw new IllegalArgumentException("Unknown event " + type);
        };
    }
}
