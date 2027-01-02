package lk.swiftlogistics.order.routes;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class RouteRepository {

    /**
     * The package is packed, and no plan has the order. Events can arrive in the wrong order,
     * so an order can be READY a moment before we know its number in the ROS.
     */
    private static final String IS_WAITING = """
            status = 'READY' AND ros_reference IS NOT NULL AND route_plan_id IS NULL
            AND (route_problem IS NOT NULL) = :withProblem
            """;
    /** The id decides when two orders have the same time. */
    private static final String URGENT_THEN_OLDEST = " ORDER BY priority = 'HIGH' DESC, created_at, id ";
    /** There is at most one: a route with an open plan cannot get a second one. */
    private static final String OPEN_PLAN_OF_ROUTE = """
            route_plan.status = 'REQUESTED' AND (route_plan.id = route.plan_id OR route_plan.route_id = route.id)
            """;

    /** The route is null when the plan is for a whole day. */
    record OpenPlan(UUID id, UUID routeId) {
    }

    private final JdbcClient jdbc;

    RouteRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // ---- request a plan

    long countDrivers(List<UUID> ids) {
        return jdbc.sql("SELECT count(*) FROM app_user WHERE id IN (:ids) AND role = 'DRIVER'")
                .param("ids", ids)
                .query(Long.class)
                .single();
    }

    /** The route is null when the plan is for a whole day, and not for one more order on an existing route. */
    void insertPlan(UUID id, LocalDate day, UUID operatorId, UUID routeId) {
        jdbc.sql("""
                        INSERT INTO route_plan (id, day, requested_by, route_id)
                        VALUES (:id, :day, :operatorId, :routeId)
                        """)
                .param("id", id)
                .param("day", day)
                .param("operatorId", operatorId)
                .param("routeId", routeId)
                .update();
    }

    /** Returns false when this driver already has a route on this day. */
    boolean insertRoute(UUID id, UUID planId, LocalDate day, UUID driverId, long maxWeightGrams) {
        return jdbc.sql("""
                        INSERT INTO route (id, plan_id, day, driver_id, max_weight_grams)
                        VALUES (:id, :planId, :day, :driverId, :maxWeightGrams)
                        ON CONFLICT (day, driver_id) DO NOTHING
                        """)
                .param("id", id)
                .param("planId", planId)
                .param("day", day)
                .param("driverId", driverId)
                .param("maxWeightGrams", maxWeightGrams)
                .update() == 1;
    }

    /**
     * Gives the waiting orders to this plan and returns their numbers in the ROS. SKIP LOCKED leaves out the orders
     * that another plan is taking right now. NO KEY: a stronger lock could block events for these orders.
     */
    List<String> reserveWaitingOrders(UUID planId, int limit) {
        return jdbc.sql("WITH next AS MATERIALIZED (SELECT id FROM client_order WHERE " + IS_WAITING
                        + URGENT_THEN_OLDEST + """
                        LIMIT :limit FOR NO KEY UPDATE SKIP LOCKED)
                        UPDATE client_order SET route_plan_id = :planId FROM next WHERE client_order.id = next.id
                        RETURNING ros_reference
                        """)
                .param("withProblem", false)
                .param("limit", limit)
                .param("planId", planId)
                .query(String.class)
                .list();
    }

    /** The same for one order. Returns nothing when this order does not wait. */
    Optional<String> reserveWaitingOrder(UUID planId, UUID orderId) {
        return jdbc.sql("UPDATE client_order SET route_plan_id = :planId WHERE id = :orderId AND " + IS_WAITING
                        + " RETURNING ros_reference")
                .param("withProblem", false)
                .param("planId", planId)
                .param("orderId", orderId)
                .query(String.class)
                .optional();
    }

    Optional<RoutePlan> findPlan(UUID id) {
        return jdbc.sql("SELECT id, day, status, problem, not_planned, requested_at FROM route_plan WHERE id = :id")
                .param("id", id)
                .query(RoutePlan.class)
                .optional();
    }

    // ---- one existing route

    /** Until the end of the transaction, nobody else can change this route. */
    Optional<LockedRoute> lockRoute(UUID id) {
        return jdbc.sql("SELECT id, day, driver_id, max_weight_grams FROM route WHERE id = :id FOR UPDATE")
                .param("id", id)
                .query(LockedRoute.class)
                .optional();
    }

    /** By the first plan of the day, or for one more order. */
    boolean isBeingPlanned(UUID routeId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM route JOIN route_plan ON " + OPEN_PLAN_OF_ROUTE
                        + " WHERE route.id = :routeId)")
                .param("routeId", routeId)
                .query(Boolean.class)
                .single();
    }

    List<String> listOpenStops(UUID routeId) {
        return jdbc.sql("""
                        SELECT ros_reference FROM route_stop
                        JOIN client_order ON client_order.id = route_stop.order_id
                        WHERE route_id = :routeId AND finished_at IS NULL
                        ORDER BY position
                        """)
                .param("routeId", routeId)
                .query(String.class)
                .list();
    }

    /** Where the driver is now. Returns nothing before the first stop. */
    Optional<Position> findLastFinishedPosition(UUID routeId) {
        return jdbc.sql("""
                        SELECT latitude, longitude FROM route_stop
                        JOIN client_order ON client_order.id = route_stop.order_id
                        WHERE route_id = :routeId AND finished_at IS NOT NULL
                        ORDER BY finished_at DESC, position DESC
                        LIMIT 1
                        """)
                .param("routeId", routeId)
                .query(Position.class)
                .optional();
    }

    void saveDriver(UUID routeId, UUID driverId) {
        jdbc.sql("UPDATE route SET driver_id = :driverId WHERE id = :routeId")
                .param("routeId", routeId)
                .param("driverId", driverId)
                .update();
    }

    // ---- the answer of the ROS

    /** Returns nothing when the plan is not open any more. */
    Optional<OpenPlan> lockOpenPlan(UUID id) {
        return jdbc.sql("SELECT id, route_id FROM route_plan WHERE id = :id AND status = 'REQUESTED' FOR UPDATE")
                .param("id", id)
                .query(OpenPlan.class)
                .optional();
    }

    void closePlan(UUID id, RoutePlan.Status status, int notPlanned, String problem) {
        jdbc.sql("UPDATE route_plan SET status = :status, not_planned = :notPlanned, problem = :problem WHERE id = :id")
                .param("id", id)
                .param("status", status.name())
                .param("notPlanned", notPlanned)
                .param("problem", problem)
                .update();
    }

    /** The place in the list is the position on the route. Only orders of this plan are taken. */
    void saveStops(UUID planId, UUID routeId, List<String> stopIds) {
        jdbc.sql("""
                        INSERT INTO route_stop (order_id, route_id, position)
                        SELECT client_order.id, :routeId, stop.position
                        FROM unnest(:stopIds::text[]) WITH ORDINALITY AS stop (id, position)
                        JOIN client_order ON client_order.ros_reference = stop.id
                        WHERE client_order.route_plan_id = :planId
                        """)
                .param("planId", planId)
                .param("routeId", routeId)
                .param("stopIds", stopIds.toArray(String[]::new))
                .update();
    }

    /**
     * The new order of the open stops, with the new stop. They all come after the last finished stop.
     * The driver can finish a stop while the ROS is planning. Then it is still in the list, and we leave it out.
     */
    void replaceOpenStops(UUID planId, UUID routeId, List<String> stopIds) {
        jdbc.sql("""
                        INSERT INTO route_stop (order_id, route_id, position)
                        SELECT client_order.id, :routeId, finished.last + stop.position
                        FROM unnest(:stopIds::text[]) WITH ORDINALITY AS stop (id, position)
                        JOIN client_order ON client_order.ros_reference = stop.id
                        LEFT JOIN route_stop AS old ON old.order_id = client_order.id
                        CROSS JOIN (SELECT coalesce(max(position), 0) AS last FROM route_stop
                                    WHERE route_id = :routeId AND finished_at IS NOT NULL) AS finished
                        WHERE (old.order_id IS NULL AND client_order.route_plan_id = :planId)
                           OR (old.route_id = :routeId AND old.finished_at IS NULL)
                        ON CONFLICT (order_id) DO UPDATE SET position = excluded.position
                        """)
                .param("planId", planId)
                .param("routeId", routeId)
                .param("stopIds", stopIds.toArray(String[]::new))
                .update();
    }

    void saveDistance(UUID routeId, long distanceMeters) {
        jdbc.sql("UPDATE route SET distance_meters = :distanceMeters WHERE id = :routeId")
                .param("routeId", routeId)
                .param("distanceMeters", distanceMeters)
                .update();
    }

    void saveProblem(UUID planId, List<String> stopIds, String problem) {
        if (stopIds.isEmpty()) {
            return;
        }
        jdbc.sql("""
                        UPDATE client_order SET route_problem = :problem
                        WHERE route_plan_id = :planId AND ros_reference IN (:stopIds)
                        """)
                .param("planId", planId)
                .param("stopIds", stopIds)
                .param("problem", problem)
                .update();
    }

    void releaseOrdersWithoutRoute(UUID planId) {
        jdbc.sql("""
                        UPDATE client_order SET route_plan_id = NULL
                        WHERE route_plan_id = :planId
                          AND NOT EXISTS (SELECT 1 FROM route_stop WHERE order_id = client_order.id)
                        """)
                .param("planId", planId)
                .update();
    }

    void deleteEmptyRoutes(UUID planId) {
        jdbc.sql("""
                        DELETE FROM route
                        WHERE plan_id = :planId AND NOT EXISTS (SELECT 1 FROM route_stop WHERE route_id = route.id)
                        """)
                .param("planId", planId)
                .update();
    }

    List<UUID> listDrivers(UUID planId) {
        return jdbc.sql("SELECT driver_id FROM route WHERE plan_id = :planId")
                .param("planId", planId)
                .query(UUID.class)
                .list();
    }

    // ---- what the driver sees and does

    List<DriverRoute.Stop> listDriverStops(UUID driverId, LocalDate day) {
        return jdbc.sql("""
                        SELECT order_id, order_number, recipient_name, address, latitude, longitude, product, quantity,
                               weight_grams, priority, client_order.note, status, reason, finished_at,
                               EXISTS (SELECT 1 FROM delivery_proof WHERE order_id = client_order.id) AS has_proof
                        FROM route_stop
                        JOIN route ON route.id = route_stop.route_id
                        JOIN client_order ON client_order.id = route_stop.order_id
                        WHERE route.day = :day AND route.driver_id = :driverId
                        ORDER BY position
                        """)
                .param("driverId", driverId)
                .param("day", day)
                .query(DriverRoute.Stop.class)
                .list();
    }

    /** Like lockRoute. Returns false when this driver has no such stop, also when the route got another driver just now. */
    boolean lockRouteOfStop(UUID orderId, UUID driverId) {
        return jdbc.sql("""
                        SELECT route.id FROM route JOIN route_stop ON route_stop.route_id = route.id
                        WHERE order_id = :orderId AND driver_id = :driverId
                        FOR UPDATE OF route
                        """)
                .param("orderId", orderId)
                .param("driverId", driverId)
                .query(UUID.class)
                .optional()
                .isPresent();
    }

    /** Returns nothing while the stop is open. */
    Optional<StopResult> findResult(UUID orderId) {
        return jdbc.sql("SELECT result, reason, note FROM route_stop WHERE order_id = :orderId AND finished_at IS NOT NULL")
                .param("orderId", orderId)
                .query(StopResult.class)
                .optional();
    }

    void saveResult(UUID orderId, StopResult result, Instant at) {
        jdbc.sql("""
                        UPDATE route_stop SET result = :result, reason = :reason, note = :note, finished_at = :at
                        WHERE order_id = :orderId
                        """)
                .param("orderId", orderId)
                .param("result", result.result().name())
                .param("reason", result.reason() == null ? null : result.reason().name())
                .param("note", result.note())
                .param("at", at.atOffset(ZoneOffset.UTC))
                .update();
    }

    // ---- what the operator sees

    List<Route> listRoutes(LocalDate day) {
        Map<UUID, List<Route.Stop>> stops = listStops(day).stream().collect(Collectors.groupingBy(Route.Stop::routeId));
        return jdbc.sql("""
                        SELECT route.id, requested_at, driver_id, name, max_weight_grams, distance_meters
                        FROM route
                        JOIN app_user ON app_user.id = route.driver_id
                        LEFT JOIN route_plan ON
                        """ + OPEN_PLAN_OF_ROUTE + """
                         WHERE route.day = :day
                        ORDER BY name, route.id
                        """)
                .param("day", day)
                .query((row, number) -> {
                    UUID id = row.getObject("id", UUID.class);
                    Timestamp planningSince = row.getTimestamp("requested_at");
                    return new Route(id, planningSince == null ? null : planningSince.toInstant(),
                            row.getObject("driver_id", UUID.class), row.getString("name"),
                            row.getLong("max_weight_grams"), row.getLong("distance_meters"),
                            stops.getOrDefault(id, List.of()));
                })
                .list();
    }

    private List<Route.Stop> listStops(LocalDate day) {
        return jdbc.sql("""
                        SELECT route_id, order_id, order_number, address, latitude, longitude, weight_grams,
                               priority, status, reason, route_stop.note, finished_at
                        FROM route_stop
                        JOIN route ON route.id = route_stop.route_id
                        JOIN client_order ON client_order.id = route_stop.order_id
                        WHERE route.day = :day
                        ORDER BY route_id, position
                        """)
                .param("day", day)
                .query(Route.Stop.class)
                .list();
    }

    /** In the order of the next plan. */
    List<WaitingOrderPage.WaitingOrder> listWaitingOrders(boolean withProblem, int limit, long offset) {
        return jdbc.sql("""
                        SELECT id AS order_id, order_number, address, latitude, longitude, weight_grams, priority,
                               created_at, route_problem AS problem
                        FROM client_order WHERE
                        """ + IS_WAITING + URGENT_THEN_OLDEST + "LIMIT :limit OFFSET :offset")
                .param("withProblem", withProblem)
                .param("limit", limit)
                .param("offset", offset)
                .query(WaitingOrderPage.WaitingOrder.class)
                .list();
    }

    long countWaitingOrders(boolean withProblem) {
        return jdbc.sql("SELECT count(*) FROM client_order WHERE " + IS_WAITING)
                .param("withProblem", withProblem)
                .query(Long.class)
                .single();
    }
}
