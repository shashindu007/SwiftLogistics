package lk.swiftlogistics.order.orders;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/orders")
class OrderController {

    private final OrderService orders;

    OrderController(OrderService orders) {
        this.orders = orders;
    }

    /** 202 means: the order is saved, and the other systems get it later. */
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    Order submit(@AuthenticationPrincipal Jwt session,
                 @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 100) String idempotencyKey,
                 @Valid @RequestBody NewOrderRequest request) {
        return orders.submit(UUID.fromString(session.getSubject()), idempotencyKey, request);
    }
}
