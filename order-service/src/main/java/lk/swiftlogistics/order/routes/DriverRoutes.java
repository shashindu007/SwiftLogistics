package lk.swiftlogistics.order.routes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import lk.swiftlogistics.order.orders.OrderDelivery;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** What a driver sees and does. Every method knows only the stops of this driver. */
@Service
public class DriverRoutes {

    private final RouteRepository routes;
    private final OrderDelivery orders;

    DriverRoutes(RouteRepository routes, OrderDelivery orders) {
        this.routes = routes;
        this.orders = orders;
    }

    DriverRoute today(UUID driverId) {
        LocalDate day = Routes.today();
        return new DriverRoute(day, routes.listDriverStops(driverId, day));
    }

    /**
     * Saves the result and returns the route with the new state. The lock on the route lets two requests at once come
     * one after the other. There is no check of the day: a driver can also be late, and the truth is what happened.
     */
    @Transactional
    DriverRoute finish(UUID driverId, UUID orderId, StopResult result) {
        result.checkReason();
        lockStop(driverId, orderId);
        Optional<StopResult> old = routes.findResult(orderId);
        if (old.isEmpty()) {
            save(orderId, result);
        } else if (!old.get().equals(result)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This stop already has another result");
        }
        return today(driverId);
    }

    /**
     * For the photo or the signature. Until the end of the transaction of the caller, nobody can finish this stop
     * or give it to another driver.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockOpenStop(UUID driverId, UUID orderId) {
        lockStop(driverId, orderId);
        if (routes.findResult(orderId).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This stop is already finished");
        }
    }

    private void lockStop(UUID driverId, UUID orderId) {
        if (!routes.lockRouteOfStop(orderId, driverId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "There is no such stop");
        }
    }

    private void save(UUID orderId, StopResult result) {
        Instant now = Instant.now();
        switch (result.result()) {
            case DELIVERED -> orders.delivered(orderId, now);
            case FAILED -> orders.failed(orderId, now, result.reason());
        }
        routes.saveResult(orderId, result, now);
    }
}
