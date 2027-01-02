package lk.swiftlogistics.integration.events;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import lk.swiftlogistics.integration.routes.PlanRequest;

/** The event route.plan.requested. The contract is in contracts/events. */
record RoutePlanRequested(@NotNull @Valid Data data) implements IncomingEvent {

    record Data(
            @NotNull UUID planId,
            @NotNull @Valid Start start,
            @NotEmpty List<@NotNull @Valid Vehicle> vehicles,
            @NotEmpty List<@NotBlank String> stopIds) {
    }

    record Start(@NotNull @Min(-90) @Max(90) Double latitude, @NotNull @Min(-180) @Max(180) Double longitude) {
    }

    record Vehicle(@NotBlank String id, @NotNull @Min(1) Long maxWeightGrams) {
    }

    @Override
    public String name() {
        return "Route plan " + data.planId;
    }

    PlanRequest toRequest() {
        return new PlanRequest(data.planId, new PlanRequest.Position(data.start.latitude, data.start.longitude),
                data.vehicles.stream().map(each -> new PlanRequest.Vehicle(each.id, each.maxWeightGrams)).toList(),
                data.stopIds);
    }
}
