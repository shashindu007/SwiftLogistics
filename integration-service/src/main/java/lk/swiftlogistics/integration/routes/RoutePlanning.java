package lk.swiftlogistics.integration.routes;

import java.util.List;
import java.util.UUID;
import lk.swiftlogistics.integration.outbox.Outbox;
import lk.swiftlogistics.integration.saga.RetryDelay;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Lets the ROS plan the routes and sends the result to order-service.
 *
 * Planning only calculates and changes nothing in the ROS. So we save nothing before the result is there: after a
 * crash, RabbitMQ still has the event, and the same plan is simply made again.
 */
@Service
public class RoutePlanning {

    private static final Logger log = LoggerFactory.getLogger(RoutePlanning.class);
    private static final String PLANNED = "route.planned";
    private static final String FAILED = "route.plan.failed";
    private static final int LONGEST_REASON = 500;

    private record Planned(UUID planId, List<PlannedRoutes.Route> routes, List<String> notPlanned,
                           List<String> unknownStops) {
    }

    private record Failed(UUID planId, String reason) {
    }

    private final RoutePlanner planner;
    private final Outbox outbox;
    private final TransactionTemplate transaction;

    RoutePlanning(RoutePlanner planner, Outbox outbox, TransactionTemplate transaction) {
        this.planner = planner;
        this.outbox = outbox;
        this.transaction = transaction;
    }

    /** Ends only when the ROS has said yes or no. */
    public void plan(PlanRequest request) throws InterruptedException {
        for (int attempt = 1; ; attempt++) {
            PlannedRoutes result;
            try {
                result = planner.plan(request);
            } catch (PlanRefusedException refused) {
                log.warn("The ROS refuses the route plan {}: {}", request.planId(), refused.getMessage());
                send(FAILED, new Failed(request.planId(), shorten(refused.getMessage())));
                return;
            } catch (RuntimeException problem) {
                // We do not give the event back to RabbitMQ. It counts that, and after 20 times the plan would be lost.
                log.warn("The ROS did not plan {}. We try again: {}", request.planId(), problem.getMessage());
                Thread.sleep(RetryDelay.afterAttempt(attempt));
                continue;
            }
            send(PLANNED, new Planned(request.planId(), result.routes(), result.notPlanned(), result.unknownStops()));
            log.info("Route plan {} has {} routes, {} stops fit in no vehicle, {} stops are unknown", request.planId(),
                    result.routes().size(), result.notPlanned().size(), result.unknownStops().size());
            return;
        }
    }

    private void send(String type, Object data) {
        transaction.executeWithoutResult(status -> outbox.add(type, data));
    }

    private String shorten(String reason) {
        return reason.substring(0, Math.min(reason.length(), LONGEST_REASON));
    }
}
