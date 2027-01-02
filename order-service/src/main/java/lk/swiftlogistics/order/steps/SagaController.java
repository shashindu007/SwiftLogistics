package lk.swiftlogistics.order.steps;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Only operators can call this. The rule is in SecurityConfig. */
@RestController
@RequestMapping("/api/v1/sagas")
class SagaController {

    private final OrderSteps steps;

    SagaController(OrderSteps steps) {
        this.steps = steps;
    }

    @GetMapping
    ProblemPage listProblems(@RequestParam(required = false) StepStatus status,
                             @RequestParam(defaultValue = "0") @Min(0) int page,
                             @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return steps.listProblems(status, page, size);
    }

    @GetMapping("/{orderId}")
    Saga get(@PathVariable UUID orderId) {
        return steps.get(orderId);
    }

    /** 202 means: the restart is saved, and integration-service does it later. */
    @PostMapping("/{orderId}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void restart(@AuthenticationPrincipal Jwt session, @PathVariable UUID orderId) {
        steps.restart(orderId, UUID.fromString(session.getSubject()));
    }
}
