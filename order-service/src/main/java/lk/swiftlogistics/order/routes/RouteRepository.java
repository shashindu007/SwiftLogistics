package lk.swiftlogistics.order.routes;

import java.time.LocalDate;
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

    void insertPlan(UUID id, LocalDate day, UUID operatorId) {
        jdbc.sql("INSERT INTO route_plan (id, day, requested_by) VALUES (:id, :day, :operatorId)")
                .param("id", id)
                .param("day", day)
                .param("operatorId", operatorId)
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

    Optional<RoutePlan> findPlan(UUID id) {
        return jdbc.sql("SELECT id, day, status, problem, not_planned, requested_at FROM route_plan WHERE id = :id")
                .param("id", id)
                .query(RoutePlan.class)
                .optional();
    }

    // ---- the answer of the ROS

    /** Returns false when the plan is not open any more. */
    boolean finishPlan(UUID id, int notPlanned) {
        return jdbc.sql("""
                        UPDATE route_plan SET status = 'PLANNED', not_planned = :notPlanned
                        WHERE id = :id AND status = 'REQUESTED'
                        """)
                .param("id", id)
                .param("notPlanned", notPlanned)
                .update() == 1;
    }

    /** Returns false when the plan is not open any more. */
    boolean failPlan(UUID id, String problem) {
        return jdbc.sql("""
                        UPDATE route_plan SET status = 'FAILED', problem = :problem
                        WHERE id = :id AND status = 'REQUESTED'
                        """)
                .param("id", id)
                .param("problem", problem)
                .update() == 1;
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

    // ---- what the operator sees

    List<Route> listRoutes(LocalDate day) {
        Map<UUID, List<Route.Stop>> stops = listStops(day).stream().collect(Collectors.groupingBy(Route.Stop::routeId));
        return jdbc.sql("""
                        SELECT route.id, plan_id, status, driver_id, name, max_weight_grams, distance_meters
                        FROM route
                        JOIN route_plan ON route_plan.id = route.plan_id
                        JOIN app_user ON app_user.id = route.driver_id
                        WHERE route.day = :day
                        ORDER BY name, route.id
                        """)
                .param("day", day)
                .query((row, number) -> {
                    UUID id = row.getObject("id", UUID.class);
                    return new Route(id, row.getObject("plan_id", UUID.class),
                            RoutePlan.Status.valueOf(row.getString("status")),
                            row.getObject("driver_id", UUID.class), row.getString("name"),
                            row.getLong("max_weight_grams"), row.getLong("distance_meters"),
                            stops.getOrDefault(id, List.of()));
                })
                .list();
    }

    private List<Route.Stop> listStops(LocalDate day) {
        return jdbc.sql("""
                        SELECT route_id, order_id, order_number, address, latitude, longitude, weight_grams,
                               priority, status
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
