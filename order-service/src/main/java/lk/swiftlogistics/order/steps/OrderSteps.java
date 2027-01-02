package lk.swiftlogistics.order.steps;

import java.util.UUID;
import lk.swiftlogistics.order.common.OrderChanged;
import lk.swiftlogistics.order.outbox.Outbox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * The steps of each order in the CMS, the WMS and the ROS, for the operator.
 * The data comes with the events of integration-service. So it is also here while that service is down.
 */
@Service
public class OrderSteps {

    private static final Logger log = LoggerFactory.getLogger(OrderSteps.class);
    private static final String RETRY_REQUESTED = "saga.retry.requested";

    /** The data of the event saga.retry.requested. */
    private record RetryRequested(String orderNumber) {
    }

    private final OrderStepRepository steps;
    private final Outbox outbox;
    private final ApplicationEventPublisher changes;

    OrderSteps(OrderStepRepository steps, Outbox outbox, ApplicationEventPublisher changes) {
        this.steps = steps;
        this.outbox = outbox;
        this.changes = changes;
    }

    /** Saves the newest state of a step. An older change than the saved one is ignored. */
    public void save(StepChange change) {
        steps.save(change);
    }

    /** The first page has the number 0. Without a status, the page has every kind of problem. */
    ProblemPage listProblems(StepStatus status, int page, int size) {
        if (status != null && !status.isProblem()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, status + " is not a problem");
        }
        String name = status == null ? null : status.name();
        // long, because a very high page number times the size does not fit into an int.
        long offset = (long) page * size;
        return new ProblemPage(steps.listProblems(name, size, offset), page, size, steps.countProblems(name));
    }

    Saga get(UUID orderId) {
        return new Saga(orderId, orderNumber(orderId), steps.findSteps(orderId), steps.findRestarts(orderId));
    }

    /**
     * The name of the operator and the event are saved together, or not at all.
     * The event has the number of the problem that the operator saw. A second click answers the same problem,
     * so it sends nothing. And integration-service ignores an answer to a problem that is over.
     */
    @Transactional
    void restart(UUID orderId, UUID operatorId) {
        String orderNumber = orderNumber(orderId);
        int sequence = steps.findAttentionSequence(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "This order needs no restart"));
        if (steps.saveRestart(orderId, sequence, operatorId)) {
            outbox.add(RETRY_REQUESTED, orderId, sequence, new RetryRequested(orderNumber));
            changes.publishEvent(new OrderChanged(orderId));
            log.info("Operator {} starts {} again", operatorId, orderNumber);
        }
    }

    private String orderNumber(UUID orderId) {
        return steps.findOrderNumber(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "There is no such order"));
    }
}
