package lk.swiftlogistics.order.routes;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Only operators can call this. The rule is in SecurityConfig. */
@RestController
@RequestMapping("/api/v1/routes")
class RouteController {

    private final RoutePlans plans;
    private final Routes routes;

    RouteController(RoutePlans plans, Routes routes) {
        this.plans = plans;
        this.routes = routes;
    }

    /** 202 means: the plan is saved, and the ROS makes the routes later. */
    @PostMapping("/plan")
    @ResponseStatus(HttpStatus.ACCEPTED)
    RoutePlan plan(@AuthenticationPrincipal Jwt session, @Valid @RequestBody NewRoutePlan request) {
        return plans.request(request, UUID.fromString(session.getSubject()));
    }

    @GetMapping("/plans/{id}")
    RoutePlan getPlan(@PathVariable UUID id) {
        return plans.get(id);
    }

    @GetMapping
    List<Route> list(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate day) {
        return routes.list(day);
    }

    @GetMapping("/waiting-orders")
    WaitingOrderPage listWaitingOrders(@RequestParam(defaultValue = "false") boolean problem,
                                       @RequestParam(defaultValue = "0") @Min(0) int page,
                                       @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return routes.listWaitingOrders(problem, page, size);
    }
}
