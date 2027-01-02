package lk.swiftlogistics.order.routes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** One request of an operator to plan a day. The problem is filled only when the plan has failed. */
record RoutePlan(UUID id, LocalDate day, Status status, String problem, int notPlanned, Instant requestedAt) {

    /** REQUESTED: the ROS has not answered yet. FAILED: the ROS refuses the plan. */
    enum Status {
        REQUESTED, PLANNED, FAILED
    }
}
