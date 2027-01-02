package lk.swiftlogistics.order.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import lk.swiftlogistics.order.IntegrationTest;
import lk.swiftlogistics.order.TestUsers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.web.client.RestClient;

/** With the real database. The simulator is played. */
@IntegrationTest
class DemoRouteControllerTest {

    private static final String PACKAGES = "http://simulator/simulator/wms/packages/";

    @Autowired
    MockMvcTester mvc;
    @Autowired
    TestUsers users;
    @Autowired
    JdbcClient jdbc;

    private final UUID route = UUID.randomUUID();

    @Test
    void onlyPackedOrdersOfThisRouteAreLoaded() throws Exception {
        createRoute();
        addStop(1, "PKG-1", "READY");
        addStop(2, "PKG-2", "READY");
        addStop(3, "PKG-3", "OUT_FOR_DELIVERY");
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer simulator = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        simulator.expect(requestTo(PACKAGES + "PKG-1/load")).andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));
        // The simulator was started again and does not know this package any more.
        simulator.expect(requestTo(PACKAGES + "PKG-2/load")).andRespond(withStatus(HttpStatus.CONFLICT));

        assertThat(new DemoRouteController(jdbc, builder, "http://simulator").load(route).loaded()).isEqualTo(1);

        simulator.verify();
    }

    private void createRoute() throws Exception {
        UUID plan = UUID.randomUUID();
        String driver = JsonPath.read(mvc.get().uri("/api/v1/auth/me").cookie(users.newDriver()).exchange()
                .getResponse().getContentAsString(), "$.id");
        jdbc.sql("INSERT INTO route_plan (id, day, status, requested_by) VALUES (:plan, '2030-01-01', 'PLANNED', :user::uuid)")
                .param("plan", plan).param("user", driver).update();
        jdbc.sql("""
                        INSERT INTO route (id, plan_id, day, driver_id, max_weight_grams)
                        VALUES (:route, :plan, '2030-01-01', :driver::uuid, 1)
                        """)
                .param("route", route).param("plan", plan).param("driver", driver).update();
    }

    private void addStop(int position, String packageNumber, String status) throws Exception {
        String order = JsonPath.read(mvc.post().uri("/api/v1/orders").cookie(users.newClient())
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"product": "Tea set", "quantity": 2, "weightGrams": 1200,
                         "recipientName": "Nimal Perera", "address": "12 Galle Road, Colombo 03",
                         "latitude": 6.9101, "longitude": 79.8508, "priority": "NORMAL"}
                        """).exchange().getResponse().getContentAsString(), "$.id");
        jdbc.sql("UPDATE client_order SET wms_reference = :number, status = :status WHERE id = :id::uuid")
                .param("number", packageNumber).param("status", status).param("id", order).update();
        jdbc.sql("INSERT INTO route_stop (order_id, route_id, position) VALUES (:id::uuid, :route, :position)")
                .param("id", order).param("route", route).param("position", position).update();
    }
}
