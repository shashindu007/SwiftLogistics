package lk.swiftlogistics.order.routes;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** What the operator sees: the routes of a day, and the orders that are on no route. */
@Service
class Routes {

    private static final ZoneId SRI_LANKA = ZoneId.of("Asia/Colombo");

    private final RouteRepository routes;

    Routes(RouteRepository routes) {
        this.routes = routes;
    }

    /** The servers use UTC. There, a new day begins 5.5 hours later than for our drivers. */
    static LocalDate today() {
        return LocalDate.now(SRI_LANKA);
    }

    /** REPEATABLE_READ: the routes and their stops are from the same moment, also when a plan ends right now. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    List<Route> list(LocalDate day) {
        return routes.listRoutes(day == null ? today() : day);
    }

    /** The first page has the number 0. */
    WaitingOrderPage listWaitingOrders(boolean withProblem, int page, int size) {
        // long, because a very high page number times the size does not fit into an int.
        long offset = (long) page * size;
        return new WaitingOrderPage(routes.listWaitingOrders(withProblem, size, offset), page, size,
                routes.countWaitingOrders(withProblem));
    }
}
