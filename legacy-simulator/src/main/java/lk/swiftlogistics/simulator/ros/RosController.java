package lk.swiftlogistics.simulator.ros;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The REST API of the ROS. The contract is contracts/ros/openapi.yaml. */
@RestController
@RequestMapping("/ros/v1")
class RosController {

    record StopAnswer(String stopId, String orderNumber) {

        static StopAnswer of(Stop stop) {
            return new StopAnswer(stop.stopId(), stop.content().orderNumber());
        }
    }

    record PlanRequest(
            @NotNull @Valid Position start,
            @NotEmpty @Size(max = 100) List<@Valid Vehicle> vehicles,
            @NotNull @Size(max = 1000) List<@NotBlank String> stopIds) {
    }

    private final RosStops stops;
    private final RoutePlanner planner;

    RosController(RosStops stops, RoutePlanner planner) {
        this.stops = stops;
        this.planner = planner;
    }

    @PostMapping("/stops")
    @ResponseStatus(HttpStatus.CREATED)
    StopAnswer add(@RequestHeader("Idempotency-Key") @NotBlank @Size(max = 100) String key,
                   @Valid @RequestBody Stop.Content content) {
        return StopAnswer.of(stops.add(key, content));
    }

    @GetMapping("/stops")
    List<StopAnswer> find(@RequestParam String orderNumber) {
        return stops.find(orderNumber).stream().map(StopAnswer::of).toList();
    }

    @DeleteMapping("/stops/{stopId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@PathVariable String stopId) {
        stops.remove(stopId);
    }

    @PostMapping("/routes/optimise")
    RoutePlan plan(@Valid @RequestBody PlanRequest request) {
        return planner.plan(request.start(), request.vehicles(), stops.getAll(request.stopIds()));
    }

    @ExceptionHandler
    ProblemDetail refused(RosRefusedException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(exception.status(), exception.getMessage());
        problem.setProperty("code", exception.code());
        return problem;
    }

    @ExceptionHandler
    ProblemDetail unknownStops(UnknownStopsException exception) {
        ProblemDetail problem = refused(exception);
        problem.setProperty("unknownStops", exception.stopIds());
        return problem;
    }
}
