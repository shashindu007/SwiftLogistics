package lk.swiftlogistics.order.routes;

import java.time.LocalDate;
import java.util.List;

/** All routes of one day. The start is the warehouse. */
record DayRoutes(LocalDate day, Position start, List<Route> routes) {
}
