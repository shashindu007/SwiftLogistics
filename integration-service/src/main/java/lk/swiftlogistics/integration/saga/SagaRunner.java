package lk.swiftlogistics.integration.saga;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Brings every order through its steps, one step after the other. When a system refuses the order,
 * the steps are undone in reverse order.
 * Each finished step is saved. So after a crash the work continues with the next step, not from the beginning.
 */
@Component
class SagaRunner {

    private static final Logger log = LoggerFactory.getLogger(SagaRunner.class);
    /** Small enough, so that all sagas of one round are finished before their 30 seconds are over. */
    private static final int BATCH_SIZE = 10;

    private final Sagas sagas;
    /** Spring puts all steps into this list, sorted by their Order annotation. */
    private final List<SagaStep> steps;

    SagaRunner(Sagas sagas, List<SagaStep> steps) {
        this.sagas = sagas;
        this.steps = steps;
    }

    @Scheduled(fixedDelay = 500)
    void runDueSagas() {
        List<DeliveryOrder> due = sagas.reserveDue(BATCH_SIZE);
        while (!due.isEmpty()) {
            // All sagas of one round run at the same time. Closing the threads waits until all are finished.
            try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
                due.forEach(order -> threads.submit(() -> run(order)));
            }
            due = sagas.reserveDue(BATCH_SIZE);
        }
    }

    private void run(DeliveryOrder order) {
        try {
            if (sagas.isUndoing(order)) {
                goBack(order);
            } else {
                goForward(order);
            }
        } catch (RuntimeException problem) {
            // Our own database has a problem. The saga is free again after its 30 seconds.
            log.warn("The saga of {} stops and continues later: {}", order.orderNumber(), problem.getMessage());
        }
    }

    private void goForward(DeliveryOrder order) {
        Set<String> finished = sagas.references(order).keySet();
        for (SagaStep step : steps) {
            if (!finished.contains(step.name()) && !execute(step, order)) {
                return;
            }
        }
        sagas.confirm(order);
    }

    private void goBack(DeliveryOrder order) {
        List<String> started = sagas.stepsToUndo(order);
        for (SagaStep step : steps.reversed()) {
            if (started.contains(step.name()) && !undo(step, order)) {
                return;
            }
        }
        sagas.reject(order);
    }

    /**
     * No database transaction is open while the other system works, because it can be slow.
     * A crash between "execute" and "stepIsDone" is not a problem: the next try gets the same reference.
     */
    private boolean execute(SagaStep step, DeliveryOrder order) {
        sagas.stepStarts(order, step.name());
        String reference;
        try {
            reference = step.execute(order);
        } catch (StepRefusedException refused) {
            log.warn("{} refuses {}: {}", step.name(), order.orderNumber(), refused.getMessage());
            sagas.stepRefused(order, step.name(), refused.getMessage());
            return false;
        } catch (RuntimeException problem) {
            // Everything that is not a clear "no" is temporary. A wrong "try again" costs only time,
            // but a wrong "no" would cancel a good order.
            String reason = firstCause(problem);
            log.warn("{} did not take {}. We try again: {}", step.name(), order.orderNumber(), reason);
            sagas.stepFailed(order, step.name(), reason);
            return false;
        }
        sagas.stepIsDone(order, step.name(), reference);
        return true;
    }

    /** Here every error is temporary. The order must be cancelled everywhere, so we never give up. */
    private boolean undo(SagaStep step, DeliveryOrder order) {
        sagas.undoStarts(order, step.name());
        try {
            step.undo(order);
        } catch (RuntimeException problem) {
            String reason = firstCause(problem);
            log.warn("{} did not cancel {}. We try again: {}", step.name(), order.orderNumber(), reason);
            sagas.undoFailed(order, step.name(), reason);
            return false;
        }
        sagas.stepIsUndone(order, step.name());
        return true;
    }

    /** It says more than the outer exception, for example "ConnectException". */
    private String firstCause(RuntimeException problem) {
        return NestedExceptionUtils.getMostSpecificCause(problem).toString();
    }
}
