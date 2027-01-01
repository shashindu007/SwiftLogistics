package lk.swiftlogistics.order.steps;

import java.time.Instant;
import java.util.UUID;

/** One step of an order has changed. The reference, the attempt and the error can be empty. */
public record StepChange(
        UUID orderId,
        int sequence,
        Instant occurredAt,
        String step,
        StepStatus status,
        String reference,
        Integer attempt,
        String error) {
}
