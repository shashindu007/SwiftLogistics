package lk.swiftlogistics.order.routes;

import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Only drivers can call this. The rule is in SecurityConfig. */
@RestController
@RequestMapping("/api/v1/driver")
class DriverRouteController {

    private final DriverRoutes routes;

    DriverRouteController(DriverRoutes routes) {
        this.routes = routes;
    }

    @GetMapping("/route")
    DriverRoute today(@AuthenticationPrincipal Jwt session) {
        return routes.today(userId(session));
    }

    /** The answer is the whole route. So a phone with a bad network needs only one request. */
    @PostMapping("/stops/{orderId}/result")
    DriverRoute finish(@AuthenticationPrincipal Jwt session, @PathVariable UUID orderId,
                       @Valid @RequestBody StopResult result) {
        return routes.finish(userId(session), orderId, result);
    }

    private UUID userId(Jwt session) {
        return UUID.fromString(session.getSubject());
    }
}
