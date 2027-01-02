package lk.swiftlogistics.order.common;

import java.util.UUID;

/**
 * A route or the plan of a day is new.
 *
 * @param driverId the driver who must know it, or null when it is only interesting for operators
 */
public record RouteChanged(UUID driverId) {

    public static final RouteChanged ONLY_FOR_OPERATORS = new RouteChanged(null);
}
