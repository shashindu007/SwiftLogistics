package lk.swiftlogistics.order.steps;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** One page of the steps with a problem. The total counts the steps on all pages. */
record ProblemPage(List<Problem> items, int page, int size, long total) {

    record Problem(UUID orderId, String orderNumber, String step, StepStatus status, int attempts,
                   String reference, String error, Instant problemSince) {
    }
}
