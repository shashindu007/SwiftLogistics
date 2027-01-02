package lk.swiftlogistics.order.routes;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import lk.swiftlogistics.order.common.RouteChanged;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** The routes of a day and their drivers, and the orders that are on no route. */
@Service
class Routes {

    private static final Logger log = LoggerFactory.getLogger(Routes.class);
    private static final ZoneId SRI_LANKA = ZoneId.of("Asia/Colombo");

    private final RouteRepository routes;
    private final Warehouse warehouse;
    private final ApplicationEventPublisher changes;

    Routes(RouteRepository routes, Warehouse warehouse, ApplicationEventPublisher changes) {
        this.routes = routes;
        this.warehouse = warehouse;
        this.changes = changes;
    }

    /** The servers use UTC. There, a new day begins 5.5 hours later than for our drivers. */
    static LocalDate today() {
        return LocalDate.now(SRI_LANKA);
    }

    static ResponseStatusException noSuchRoute() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "There is no such route");
    }

    /** REPEATABLE_READ: the routes and their stops are from the same moment, also when a plan ends right now. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    DayRoutes list(LocalDate wantedDay) {
        LocalDate day = wantedDay == null ? today() : wantedDay;
        return new DayRoutes(day, warehouse.position(), routes.listRoutes(day));
    }

    /** The first page has the number 0. */
    WaitingOrderPage listWaitingOrders(boolean withProblem, int page, int size) {
        // long, because a very high page number times the size does not fit into an int.
        long offset = (long) page * size;
        return new WaitingOrderPage(routes.listWaitingOrders(withProblem, size, offset), page, size,
                routes.countWaitingOrders(withProblem));
    }

    /** Only before the work begins. Later, nobody could say who has delivered what. */
    @Transactional
    void changeDriver(UUID routeId, UUID newDriverId) {
        LockedRoute route = routes.lockRoute(routeId).orElseThrow(Routes::noSuchRoute);
        route.checkDayIsNotOver();
        if (routes.countDrivers(List.of(newDriverId)) == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "There is no such driver");
        }
        if (routes.findLastFinishedPosition(routeId).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The driver has already finished a stop");
        }
        try {
            routes.saveDriver(routeId, newDriverId);
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This driver already has a route on this day");
        }
        changes.publishEvent(new RouteChanged(route.driverId()));
        changes.publishEvent(new RouteChanged(newDriverId));
        log.info("The route {} goes from driver {} to driver {}", routeId, route.driverId(), newDriverId);
    }
}
