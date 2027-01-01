package lk.swiftlogistics.integration.events;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * The event saga.retry.requested. The sequence is the number of the event that the operator answers.
 * The contract is in contracts/events.
 */
record SagaRetryRequested(@NotNull UUID orderId, @NotNull Integer sequence, @NotNull @Valid Data data)
        implements OrderEvent {

    record Data(@NotBlank String orderNumber) {
    }

    @Override
    public String orderNumber() {
        return data.orderNumber;
    }
}
