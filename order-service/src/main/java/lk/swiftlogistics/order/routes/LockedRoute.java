package lk.swiftlogistics.order.routes;

import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** A route that only this transaction can change until its end. */
record LockedRoute(UUID id, LocalDate day, UUID driverId, long maxWeightGrams) {

    void checkDayIsNotOver() {
        if (day.isBefore(Routes.today())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The day of this route is over");
        }
    }
}
