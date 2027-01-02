package lk.swiftlogistics.integration.routes;

import java.util.List;
import java.util.UUID;

/** What the operator wants: routes for these vehicles and stops. */
public record PlanRequest(UUID planId, Position start, List<Vehicle> vehicles, List<String> stopIds) {

    public record Position(double latitude, double longitude) {
    }

    public record Vehicle(String id, long maxWeightGrams) {
    }
}
