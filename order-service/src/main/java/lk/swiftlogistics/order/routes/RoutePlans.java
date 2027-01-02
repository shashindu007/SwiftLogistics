package lk.swiftlogistics.order.routes;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import lk.swiftlogistics.order.outbox.Outbox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Requests a route plan from the ROS and saves its answer. The answer comes later, as an event. */
@Service
class RoutePlans {

    private static final Logger log = LoggerFactory.getLogger(RoutePlans.class);
    /** The ROS plans at most so many stops at once. The other orders wait for the next plan. */
    private static final int MOST_ORDERS = 1000;
    private static final String UNKNOWN_TO_THE_ROS = "The ROS does not know this order";

    private final RouteRepository routes;
    private final Outbox outbox;
    private final RoutePlanRequested.Start start;

    RoutePlans(RouteRepository routes, Outbox outbox, @Value("${routes.start.latitude}") double latitude,
               @Value("${routes.start.longitude}") double longitude) {
        this.routes = routes;
        this.outbox = outbox;
        this.start = new RoutePlanRequested.Start(latitude, longitude);
    }

    /** The plan, its empty routes, the reserved orders and the event are saved together, or not at all. */
    @Transactional
    RoutePlan request(NewRoutePlan request, UUID operatorId) {
        if (request.day().isBefore(Routes.today())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This day is over");
        }
        checkDrivers(request.vehicles());

        UUID planId = UUID.randomUUID();
        routes.insertPlan(planId, request.day(), operatorId);
        List<RoutePlanRequested.Vehicle> vehicles = createEmptyRoutes(planId, request.day(), request.vehicles());
        List<String> stopIds = routes.reserveWaitingOrders(planId, MOST_ORDERS);
        if (stopIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No order is waiting for a route");
        }
        outbox.add(RoutePlanRequested.TYPE, new RoutePlanRequested(planId, start, vehicles, stopIds));
        log.info("Operator {} requests the route plan {} with {} vehicles and {} orders",
                operatorId, planId, vehicles.size(), stopIds.size());
        return get(planId);
    }

    RoutePlan get(UUID planId) {
        return routes.findPlan(planId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "There is no such plan"));
    }

    /**
     * The answer can come twice. Only an open plan can be finished, so the second answer changes nothing.
     * At the end, each order of the plan is on one route, or it is free again.
     */
    @Transactional
    void finish(RouteEvent event) {
        RouteEvent.Data answer = event.data();
        UUID planId = answer.planId();
        boolean hasRoutes = event.type().equals(RouteEvent.PLANNED);
        boolean wasOpen = hasRoutes
                ? routes.finishPlan(planId, answer.notPlanned().size())
                : routes.failPlan(planId, answer.reason());
        if (!wasOpen) {
            log.info("The route plan {} is not open any more. We ignore {}", planId, event.type());
            return;
        }
        if (hasRoutes) {
            for (RouteEvent.PlannedRoute route : answer.routes()) {
                routes.saveStops(planId, route.vehicleId(), route.stopIds());
                routes.saveDistance(route.vehicleId(), route.distanceMeters());
            }
            routes.saveProblem(planId, answer.unknownStops(), UNKNOWN_TO_THE_ROS);
        }
        routes.releaseOrdersWithoutRoute(planId);
        // Otherwise a driver without work could not get a route in a second plan for this day.
        routes.deleteEmptyRoutes(planId);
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
