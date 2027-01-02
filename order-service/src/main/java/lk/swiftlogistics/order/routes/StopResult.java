package lk.swiftlogistics.order.routes;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lk.swiftlogistics.order.orders.DeliveryFailure;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * What happened at a stop. The reason and the note are only for FAILED.
 * It is a record, so two results with the same values are equal. So we see when a phone sends the same one again.
 */
record StopResult(@NotNull Result result, DeliveryFailure reason, @Size(max = 500) String note) {

    enum Result { DELIVERED, FAILED }

    void checkReason() {
        if (result == Result.FAILED && reason == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A failed delivery needs a reason");
        }
        if (result == Result.DELIVERED && (reason != null || note != null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only a failed delivery has a reason and a note");
        }
    }
}
