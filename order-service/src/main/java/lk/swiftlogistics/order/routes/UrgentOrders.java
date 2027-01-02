package lk.swiftlogistics.order.routes;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lk.swiftlogistics.order.common.RouteChanged;
import lk.swiftlogistics.order.outbox.Outbox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Puts one more order on a route that is already planned. The ROS plans this one route again, with its open stops
 * and the new order. Finished stops never move. If anything does not fit, the route stays as it was.
 */
@Service
class UrgentOrders {

    private static final Logger log = LoggerFactory.getLogger(UrgentOrders.class);

    private final RouteRepository routes;
    private final Warehouse warehouse;
    private final Outbox outbox;
    private final ApplicationEventPublisher changes;

    UrgentOrders(RouteRepository routes, Warehouse warehouse, Outbox outbox, ApplicationEventPublisher changes) {
        this.routes = routes;
        this.warehouse = warehouse;
        this.outbox = outbox;
        this.changes = changes;
    }

    /** The lock on the route lets two requests at once come one after the other. The second one sees the open plan. */
    @Transactional
    RoutePlan add(UUID routeId, UUID orderId, UUID operatorId) {
        LockedRoute route = routes.lockRoute(routeId).orElseThrow(Routes::noSuchRoute);
        route.checkDayIsNotOver();
        if (routes.isBeingPlanned(routeId)) {
            throw conflict("The ROS is planning this route right now. Please try again in a moment");
        }
        List<String> stopIds = new ArrayList<>(routes.listOpenStops(routeId));
        if (stopIds.isEmpty()) {
            throw conflict("All stops of this route are finished");
        }

        UUID planId = UUID.randomUUID();
        routes.insertPlan(planId, route.day(), operatorId, routeId);
        stopIds.add(routes.reserveWaitingOrder(planId, orderId)
                .orElseThrow(() -> conflict("This order does not wait for a route")));
        outbox.add(RoutePlanRequested.TYPE, new RoutePlanRequested(planId,
                routes.findLastFinishedPosition(routeId).orElse(warehouse.position()),
                List.of(new RoutePlanRequested.Vehicle(routeId, route.maxWeightGrams())), stopIds));
        changes.publishEvent(RouteChanged.ONLY_FOR_OPERATORS);
        log.info("Operator {} adds order {} to the route {}", operatorId, orderId, routeId);
        return routes.findPlan(planId).orElseThrow();
    }

    /** {@link RoutePlans} calls it, in its transaction, and only for the first answer. */
    void finish(UUID planId, UUID routeId, RouteEvent event) {
        LockedRoute route = routes.lockRoute(routeId).orElseThrow();
        Optional<String> problem = problemWith(event);
        if (problem.isPresent()) {
            routes.closePlan(planId, RoutePlan.Status.FAILED, 0, problem.get());
            if (event.type().equals(RouteEvent.PLANNED)) {
                routes.saveProblem(planId, event.data().unknownStops(), RoutePlans.UNKNOWN_TO_THE_ROS);
            }
            routes.releaseOrdersWithoutRoute(planId);
            changes.publishEvent(RouteChanged.ONLY_FOR_OPERATORS);
            log.info("The route {} stays as it was: {}", routeId, problem.get());
            return;
        }
        RouteEvent.PlannedRoute planned = event.data().routes().getFirst();
        routes.replaceOpenStops(planId, routeId, planned.stopIds());
        routes.saveDistance(routeId, planned.distanceMeters());
        routes.closePlan(planId, RoutePlan.Status.PLANNED, 0, null);
        changes.publishEvent(new RouteChanged(route.driverId()));
        log.info("The route {} has one more order", routeId);
    }

    /** The ROS can also leave out another stop than the new one. Then the driver would lose an order. */
    private Optional<String> problemWith(RouteEvent event) {
        RouteEvent.Data answer = event.data();
        if (event.type().equals(RouteEvent.FAILED)) {
            return Optional.of(answer.reason());
        }
        if (!answer.unknownStops().isEmpty()) {
            return Optional.of("The ROS does not know " + answer.unknownStops().size() + " of the stops");
        }
        if (!answer.notPlanned().isEmpty() || answer.routes().size() != 1) {
            return Optional.of("The vehicle cannot carry one more order like this");
        }
        return Optional.empty();
    }

    private ResponseStatusException conflict(String reason) {
        return new ResponseStatusException(HttpStatus.CONFLICT, reason);
    }
}
