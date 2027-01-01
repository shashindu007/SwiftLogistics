package lk.swiftlogistics.integration.comparison;

import java.util.Optional;

/** One order and one system, and what our saga says about them. The reference can be empty. */
record Expectation(String orderNumber, String sagaStatus, String system, String reference) {

    boolean isConfirmed() {
        return sagaStatus.equals("CONFIRMED");
    }

    boolean isRejected() {
        return sagaStatus.equals("REJECTED");
    }

    /** Only a finished saga knows exactly what the other systems must say. */
    boolean isFinished() {
        return isConfirmed() || isRejected();
    }

    /** The answer of the system is empty when the order is not active there. */
    Optional<String> problemWith(Optional<String> active) {
        if (isRejected()) {
            return active.map(found -> "The order is rejected, but it is still active as " + found);
        }
        if (active.isEmpty()) {
            return Optional.of("The order is confirmed, but it is not active");
        }
        if (!active.get().equals(reference)) {
            return Optional.of("Our reference is " + reference + ", but the order is active as " + active.get());
        }
        return Optional.empty();
    }
}
