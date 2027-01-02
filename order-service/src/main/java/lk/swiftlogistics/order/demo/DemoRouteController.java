package lk.swiftlogistics.order.demo;

import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/**
 * Plays the worker who puts the packages of a route on the vehicle. In real work, a person in the warehouse does this.
 * Exists only in demo mode, like {@link DemoController}.
 */
@RestController
@RequestMapping("/api/v1/demo/routes")
@ConditionalOnBooleanProperty("demo.enabled")
class DemoRouteController {

    record Loaded(int loaded) {
    }

    private final JdbcClient jdbc;
    private final RestClient simulator;

    DemoRouteController(JdbcClient jdbc, RestClient.Builder builder, @Value("${demo.simulator-url}") String url) {
        this.jdbc = jdbc;
        this.simulator = builder.baseUrl(url).build();
    }

    @PostMapping("/{id}/load")
    Loaded load(@PathVariable UUID id) {
        return new Loaded((int) packagesOf(id).stream().filter(this::load).count());
    }

    private List<String> packagesOf(UUID routeId) {
        return jdbc.sql("""
                        SELECT wms_reference FROM client_order
                        JOIN route_stop ON route_stop.order_id = client_order.id
                        WHERE route_id = :routeId AND status = 'READY' AND wms_reference IS NOT NULL
                        """)
                .param("routeId", routeId)
                .query(String.class)
                .list();
    }

    /** Returns false when the package is already on the vehicle, or when the simulator does not know it any more. */
    private boolean load(String packageNumber) {
        try {
            simulator.post().uri("/simulator/wms/packages/{number}/load", packageNumber).retrieve().toBodilessEntity();
            return true;
        } catch (HttpClientErrorException.Conflict notPossible) {
            return false;
        } catch (RestClientException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The simulator does not answer", exception);
        }
    }
}
