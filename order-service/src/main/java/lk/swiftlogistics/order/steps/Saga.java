package lk.swiftlogistics.order.steps;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** All that an operator sees about one order. */
record Saga(UUID orderId, String orderNumber, List<Step> steps, List<Restart> restarts) {

    record Step(String step, StepStatus status, int attempts, String reference, String error, Instant problemSince) {
    }

    /** The name of the operator, and when they started the order again. */
    record Restart(String operator, Instant requestedAt) {
    }
}
