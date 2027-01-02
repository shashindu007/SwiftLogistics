package lk.swiftlogistics.order;

import java.util.UUID;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Puts orders on a route without a plan and without the ROS. */
@TestComponent
public class TestRoutes {

    private final JdbcClient jdbc;

    TestRoutes(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** A route of today with one stop. The driver must not have a route yet. */
    public void putOnRoute(String order, String driver) {
        UUID plan = UUID.randomUUID();
        UUID route = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO route_plan (id, day, status, requested_by)
                        VALUES (:plan, (now() AT TIME ZONE 'Asia/Colombo')::date, 'PLANNED', :driver::uuid)
                        """)
                .param("plan", plan).param("driver", driver).update();
        jdbc.sql("""
                        INSERT INTO route (id, plan_id, day, driver_id, max_weight_grams)
                        SELECT :route, id, day, :driver::uuid, 500000 FROM route_plan WHERE id = :plan
                        """)
                .param("route", route).param("plan", plan).param("driver", driver).update();
        jdbc.sql("INSERT INTO route_stop (order_id, route_id, position) VALUES (:order::uuid, :route, 1)")
                .param("order", order).param("route", route).update();
    }
}
