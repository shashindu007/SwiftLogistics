package lk.swiftlogistics.order.orders;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import lk.swiftlogistics.order.limits.Limit;
import lk.swiftlogistics.order.limits.RequestLimits;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/orders")
class OrderController {

    private final OrderService orders;
    private final RequestLimits limits;

    OrderController(OrderService orders, RequestLimits limits) {
        this.orders = orders;
        this.limits = limits;
    }

    /** 202 means: the order is saved, and the other systems get it later. */
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    Order submit(@AuthenticationPrincipal Jwt session,
                 @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 100) String idempotencyKey,
                 @Valid @RequestBody NewOrderRequest request) {
        limits.check(Limit.ORDER, session.getSubject());
        return orders.submit(userId(session), idempotencyKey, request);
    }

    @GetMapping
    OrderPage list(@AuthenticationPrincipal Jwt session,
                   HttpServletRequest http,
                   @RequestParam(defaultValue = "0") @Min(0) int page,
                   @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return orders.list(userId(session), http.isUserInRole("OPERATOR"), page, size);
    }

    @GetMapping("/{id}")
    Order get(@AuthenticationPrincipal Jwt session, HttpServletRequest http, @PathVariable UUID id) {
        return orders.get(id, userId(session), http.isUserInRole("OPERATOR"));
    }

    @GetMapping("/{id}/timeline")
    List<TimelineEntry> timeline(@AuthenticationPrincipal Jwt session, HttpServletRequest http, @PathVariable UUID id) {
        return orders.timeline(id, userId(session), http.isUserInRole("OPERATOR"));
    }

    private UUID userId(Jwt session) {
        return UUID.fromString(session.getSubject());
    }
}
