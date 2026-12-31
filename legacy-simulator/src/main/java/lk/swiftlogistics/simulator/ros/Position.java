package lk.swiftlogistics.simulator.ros;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

/** A place on the map. */
record Position(
        @NotNull @DecimalMin("-90") @DecimalMax("90") Double latitude,
        @NotNull @DecimalMin("-180") @DecimalMax("180") Double longitude) {

    private static final double EARTH_RADIUS_METERS = 6_371_000;

    /** The straight line over the surface of the earth, in meters (haversine formula). */
    double distanceTo(Position other) {
        double lat1 = Math.toRadians(latitude);
        double lat2 = Math.toRadians(other.latitude);
        double halfLat = Math.sin((lat2 - lat1) / 2);
        double halfLon = Math.sin(Math.toRadians(other.longitude - longitude) / 2);
        double a = halfLat * halfLat + Math.cos(lat1) * Math.cos(lat2) * halfLon * halfLon;
        return 2 * EARTH_RADIUS_METERS * Math.asin(Math.sqrt(a));
    }

    /** A simple box around Sri Lanka. */
    boolean isInDeliveryArea() {
        return latitude >= 5.8 && latitude <= 9.9 && longitude >= 79.5 && longitude <= 82.0;
    }
}
