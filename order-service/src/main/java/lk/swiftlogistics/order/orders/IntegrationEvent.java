package lk.swiftlogistics.order.orders;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lk.swiftlogistics.order.events.IncomingEvent;
import lk.swiftlogistics.order.steps.StepChange;
import lk.swiftlogistics.order.steps.StepStatus;

/** An event from integration-service. It has only the fields that we need. The contracts are in contracts/events. */
record IntegrationEvent(
        @NotNull UUID eventId,
        @NotNull String type,
        @NotNull UUID orderId,
        @NotNull Integer sequence,
        @NotNull Instant occurredAt,
        @NotNull Data data) implements IncomingEvent {

    static final String STEP_CHANGED = "saga.step.changed";
    static final String ORDER_CONFIRMED = "order.confirmed";
    static final String ORDER_REJECTED = "order.rejected";
    static final String PACKAGE_CHANGED = "package.status.changed";

    private static final Set<String> SYSTEMS = Set.of("CMS", "WMS", "ROS");

    /** Each type of event fills only some of these fields. */
    record Data(String status, Map<String, String> references, String reason,
                String step, String reference, Integer attempt, String error) {
    }

    @Override
    public String name() {
        return type + " for order " + orderId;
    }

    @Override
    public void check() {
        orderStatus();
        if (type.equals(STEP_CHANGED)) {
            stepChange();
        }
        if (type.equals(ORDER_CONFIRMED)
                && (data.references == null || !data.references.keySet().containsAll(SYSTEMS))) {
            throw new IllegalArgumentException("A reference is missing");
        }
        if (type.equals(ORDER_REJECTED) && (data.reason == null || data.reason.isBlank())) {
            throw new IllegalArgumentException("The reason is missing");
        }
    }

    /** Only for STEP_CHANGED: what the operator sees about this step. */
    StepChange stepChange() {
        if (data.step == null || !SYSTEMS.contains(data.step)) {
            throw new IllegalArgumentException("Unknown step " + data.step);
        }
        if (data.status == null) {
            throw new IllegalArgumentException("The status of the step is missing");
        }
        return new StepChange(orderId, sequence, occurredAt, data.step, StepStatus.valueOf(data.status),
                data.reference, data.attempt, data.error);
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
