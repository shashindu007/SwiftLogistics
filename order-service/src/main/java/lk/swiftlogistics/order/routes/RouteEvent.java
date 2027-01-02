package lk.swiftlogistics.order.routes;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import lk.swiftlogistics.order.events.IncomingEvent;

/** The answer to a route plan. It has only the fields that we need. The contracts are in contracts/events. */
record RouteEvent(@NotNull String type, @NotNull @Valid Data data) implements IncomingEvent {

    static final String PLANNED = "route.planned";
    static final String FAILED = "route.plan.failed";

    /** Each type of event fills only some of these fields. */
    record Data(@NotNull UUID planId, List<@NotNull @Valid PlannedRoute> routes, List<String> notPlanned,
                List<String> unknownStops, String reason) {
    }

    record PlannedRoute(@NotNull UUID vehicleId, @NotNull List<@NotNull String> stopIds, @NotNull Long distanceMeters) {
    }

    @Override
    public void check() {
        switch (type) {
            case PLANNED -> {
                if (data.routes == null || data.notPlanned == null || data.unknownStops == null) {
                    throw new IllegalArgumentException("A list is missing");
                }
            }
            case FAILED -> {
                if (data.reason == null || data.reason.isBlank()) {
                    throw new IllegalArgumentException("The reason is missing");
                }
            }
            default -> throw new IllegalArgumentException("Unknown event " + type);
        }
    }

    @Override
    public String name() {
        return type + " for plan " + data.planId;
    }
}
