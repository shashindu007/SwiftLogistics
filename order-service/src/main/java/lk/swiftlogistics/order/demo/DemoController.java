package lk.swiftlogistics.order.demo;

import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/**
 * Passes the clicks of an operator to the simulator, which has no login of its own.
 * Without demo.enabled=true, Spring does not create this class. So in real work the address does not exist.
 * Only operators can call it. The rule is in SecurityConfig.
 */
@RestController
@RequestMapping("/api/v1/demo/switches")
@ConditionalOnBooleanProperty("demo.enabled")
class DemoController {

    /** The same names as in the simulator. So nothing else can come into the address that we call. */
    enum LegacySystem {
        CMS, WMS, ROS
    }

    enum FailureMode {
        NORMAL, DOWN, SLOW, REFUSE, LOSE_ANSWER
    }

    private static final ParameterizedTypeReference<Map<LegacySystem, FailureMode>> SWITCHES =
            new ParameterizedTypeReference<>() {
            };

    private final RestClient simulator;

    DemoController(RestClient.Builder builder, @Value("${demo.simulator-url}") String url) {
        this.simulator = builder.baseUrl(url).build();
    }

    @GetMapping
    Map<LegacySystem, FailureMode> all() {
        return ask(simulator.get().uri("/simulator/switches"));
    }

    @PutMapping("/{system}/{mode}")
    Map<LegacySystem, FailureMode> set(@PathVariable LegacySystem system, @PathVariable FailureMode mode) {
        return ask(simulator.put().uri("/simulator/switches/{system}/{mode}", system, mode));
    }

    private Map<LegacySystem, FailureMode> ask(RestClient.RequestHeadersSpec<?> request) {
        try {
            return request.retrieve().body(SWITCHES);
        } catch (RestClientException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The simulator does not answer", exception);
        }
    }
}
