package lk.swiftlogistics.order.routes;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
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

/** Requests the routes of a day from the ROS and saves its answer. The answer comes later, as an event. */
@Service
class RoutePlans {

    static final String UNKNOWN_TO_THE_ROS = "The ROS does not know this order";

    private static final Logger log = LoggerFactory.getLogger(RoutePlans.class);
    /** The ROS plans at most so many stops at once. The other orders wait for the next plan. */
    private static final int MOST_ORDERS = 1000;

    private final RouteRepository routes;
    private final UrgentOrders urgentOrders;
    private final Warehouse warehouse;
    private final Outbox outbox;
    private final ApplicationEventPublisher changes;

    RoutePlans(RouteRepository routes, UrgentOrders urgentOrders, Warehouse warehouse, Outbox outbox,
               ApplicationEventPublisher changes) {
        this.routes = routes;
        this.urgentOrders = urgentOrders;
        this.warehouse = warehouse;
        this.outbox = outbox;
        this.changes = changes;
    }

    /** The plan, its empty routes, the reserved orders and the event are saved together, or not at all. */
    @Transactional
    RoutePlan request(NewRoutePlan request, UUID operatorId) {
        if (request.day().isBefore(Routes.today())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This day is over");
        }
        checkDrivers(request.vehicles());

        UUID planId = UUID.randomUUID();
        routes.insertPlan(planId, request.day(), operatorId, null);
        List<RoutePlanRequested.Vehicle> vehicles = createEmptyRoutes(planId, request.day(), request.vehicles());
        List<String> stopIds = routes.reserveWaitingOrders(planId, MOST_ORDERS);
        if (stopIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No order is waiting for a route");
        }
        outbox.add(RoutePlanRequested.TYPE,
                new RoutePlanRequested(planId, warehouse.position(), vehicles, stopIds));
        changes.publishEvent(RouteChanged.ONLY_FOR_OPERATORS);
        log.info("Operator {} requests the route plan {} with {} vehicles and {} orders",
                operatorId, planId, vehicles.size(), stopIds.size());
        return get(planId);
    }

    RoutePlan get(UUID planId) {
        return routes.findPlan(planId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "There is no such plan"));
    }

    /** The answer can come twice. Only an open plan can be finished, so the second answer changes nothing. */
    @Transactional
    void finish(RouteEvent event) {
        UUID planId = event.data().planId();
        Optional<RouteRepository.OpenPlan> plan = routes.lockOpenPlan(planId);
        if (plan.isEmpty()) {
            log.info("The route plan {} is not open any more. We ignore {}", planId, event.type());
        } else if (plan.get().routeId() != null) {
            urgentOrders.finish(planId, plan.get().routeId(), event);
        } else {
            finishDay(planId, event);
        }
    }

    /** At the end, each order of the plan is on one route, or it is free again. */
    private void finishDay(UUID planId, RouteEvent event) {
        RouteEvent.Data answer = event.data();
        if (event.type().equals(RouteEvent.PLANNED)) {
            for (RouteEvent.PlannedRoute route : answer.routes()) {
                routes.saveStops(planId, route.vehicleId(), route.stopIds());
                routes.saveDistance(route.vehicleId(), route.distanceMeters());
            }
            routes.saveProblem(planId, answer.unknownStops(), UNKNOWN_TO_THE_ROS);
            routes.closePlan(planId, RoutePlan.Status.PLANNED, answer.notPlanned().size(), null);
        } else {
            routes.closePlan(planId, RoutePlan.Status.FAILED, 0, answer.reason());
        }
        routes.releaseOrdersWithoutRoute(planId);
        // Otherwise a driver without work could not get a route in a second plan for this day.
        routes.deleteEmptyRoutes(planId);

        changes.publishEvent(RouteChanged.ONLY_FOR_OPERATORS);
        routes.listDrivers(planId).forEach(driverId -> changes.publishEvent(new RouteChanged(driverId)));
        log.info("The route plan {} is finished with {}", planId, event.type());
    }

    private void checkDrivers(List<NewRoutePlan.Vehicle> vehicles) {
        List<UUID> drivers = vehicles.stream().map(NewRoutePlan.Vehicle::driverId).distinct().toList();
        if (drivers.size() < vehicles.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A driver is in the list twice");
        }
        if (routes.countDrivers(drivers) < drivers.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "One of the drivers does not exist");
        }
    }

    /** Always in the order of the drivers. Otherwise two requests at once could wait for each other forever. */
    private List<RoutePlanRequested.Vehicle> createEmptyRoutes(UUID planId, LocalDate day,
                                                               List<NewRoutePlan.Vehicle> requested) {
        List<RoutePlanRequested.Vehicle> vehicles = new ArrayList<>();
        for (NewRoutePlan.Vehicle each : requested.stream()
                .sorted(Comparator.comparing(NewRoutePlan.Vehicle::driverId)).toList()) {
            UUID routeId = UUID.randomUUID();
            if (!routes.insertRoute(routeId, planId, day, each.driverId(), each.maxWeightGrams())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "One of the drivers already has a route on this day");
            }
            vehicles.add(new RoutePlanRequested.Vehicle(routeId, each.maxWeightGrams()));
        }
        return vehicles;
    }
}
