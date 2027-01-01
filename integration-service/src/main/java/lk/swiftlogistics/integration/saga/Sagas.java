package lk.swiftlogistics.integration.saga;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lk.swiftlogistics.integration.outbox.Outbox;
import lk.swiftlogistics.integration.saga.SagaRepository.PackageOwner;
import lk.swiftlogistics.integration.saga.SagaRepository.PackageState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A saga is the way of one order through the CMS, the WMS and the ROS.
 * This class saves each change of a saga together with its event. {@link SagaRunner} does the work.
 */
@Service
public class Sagas {

    private static final Logger log = LoggerFactory.getLogger(Sagas.class);
    /** Longer than any step can take. After a crash, another copy of the service continues after this time. */
    private static final Duration RESERVATION = Duration.ofSeconds(30);

    /** The data of the event saga.step.changed. */
    private record StepChanged(String orderNumber, String step, String status, String reference) {
    }

    /** The data of the event order.confirmed. */
    private record OrderConfirmed(String orderNumber, Map<String, String> references) {
    }

    /** The data of the event order.rejected. */
    private record OrderRejected(String orderNumber, String reason) {
    }

    /** The data of the event package.status.changed. */
    private record PackageChanged(String orderNumber, String packageNumber, String status) {
    }

    private final SagaRepository sagas;
    private final Outbox outbox;

    Sagas(SagaRepository sagas, Outbox outbox) {
        this.sagas = sagas;
        this.outbox = outbox;
    }

    /** The same order can come more than once. Only the first time creates a saga. */
    public void start(DeliveryOrder order) {
        if (sagas.insert(order)) {
            log.info("Saved a saga for {}", order.orderNumber());
        } else if (sagas.findOrderId(order.orderNumber()).equals(Optional.of(order.orderId()))) {
            log.info("{} already has a saga", order.orderNumber());
        } else {
            throw new DataIntegrityViolationException(order.orderNumber() + " belongs to another order");
        }
    }

    List<DeliveryOrder> reserveDue(int limit) {
        return sagas.reserveDue(limit);
    }

    Map<String, String> references(DeliveryOrder order) {
        return sagas.references(order.orderId());
    }

    /**
     * Each step gets a new reservation, so a saga with many slow steps does not lose it in the middle.
     * Only the first attempt sends an event. Otherwise a long failure would send thousands of them.
     */
    @Transactional
    void stepStarts(DeliveryOrder order, String step) {
        sagas.waitFor(order.orderId(), RESERVATION);
        boolean firstAttempt = sagas.startStep(order.orderId(), step).filter(attempt -> attempt == 1).isPresent();
        if (firstAttempt) {
            send("saga.step.changed", order.orderId(), new StepChanged(order.orderNumber(), step, "RUNNING", null));
        }
    }

    @Transactional
    void stepIsDone(DeliveryOrder order, String step, String reference) {
        if (sagas.finishStep(order.orderId(), step, reference)) {
            send("saga.step.changed", order.orderId(), new StepChanged(order.orderNumber(), step, "DONE", reference));
        }
    }

    /** A permanent error: the system said no. Another try would get the same answer, so the order goes back. */
    @Transactional
    void stepRefused(DeliveryOrder order, String step, String reason) {
        if (sagas.refuseStep(order.orderId(), step, reason)) {
            sagas.startUndo(order.orderId(), reason);
            send("saga.step.changed", order.orderId(), new StepChanged(order.orderNumber(), step, "REFUSED", null));
        }
    }

    /** A temporary error: the system is down or slow. This says nothing about the order, so we try again later. */
    @Transactional
    void stepFailed(DeliveryOrder order, String step, String error) {
        sagas.saveError(order.orderId(), step, error)
                .ifPresent(attempts -> sagas.waitFor(order.orderId(), RetryDelay.afterAttempt(attempts)));
    }

    @Transactional
    void confirm(DeliveryOrder order) {
        if (sagas.confirm(order.orderId())) {
            send("order.confirmed", order.orderId(), new OrderConfirmed(order.orderNumber(), references(order)));
            log.info("{} is confirmed", order.orderNumber());
            // The warehouse was faster than the ROS. Now order-service can hear it too.
            sagas.findPackage(order.orderId())
                    .ifPresent(state -> sendPackage(order.orderId(), order.orderNumber(), state));
        }
    }

    // ---- the way back

    boolean isUndoing(DeliveryOrder order) {
        return sagas.isUndoing(order.orderId());
    }

    List<String> stepsToUndo(DeliveryOrder order) {
        return sagas.stepsToUndo(order.orderId());
    }

    @Transactional
    void undoStarts(DeliveryOrder order, String step) {
        sagas.waitFor(order.orderId(), RESERVATION);
        sagas.countUndoAttempt(order.orderId(), step);
    }

    @Transactional
    void undoFailed(DeliveryOrder order, String step, String error) {
        sagas.saveUndoError(order.orderId(), step, error)
                .ifPresent(attempts -> sagas.waitFor(order.orderId(), RetryDelay.afterAttempt(attempts)));
    }

    @Transactional
    void stepIsUndone(DeliveryOrder order, String step) {
        if (sagas.finishUndo(order.orderId(), step)) {
            send("saga.step.changed", order.orderId(), new StepChanged(order.orderNumber(), step, "UNDONE", null));
        }
    }

    /** Only now the client sees the reason, because now the order is cancelled everywhere. */
    @Transactional
    void reject(DeliveryOrder order) {
        sagas.reject(order.orderId()).ifPresent(reason -> {
            send("order.rejected", order.orderId(), new OrderRejected(order.orderNumber(), reason));
            log.info("{} is rejected: {}", order.orderNumber(), reason);
        });
    }

    // ---- events of the warehouse

    /**
     * The warehouse packed the package or loaded it. This can happen before the ROS has the order, and the ROS can
     * still refuse it. So we only save it until the saga is confirmed, and {@link #confirm} sends it.
     */
    @Transactional
    public void packageChanged(String orderNumber, String packageNumber, String status) {
        PackageState state = new PackageState(packageNumber, status);
        Optional<PackageOwner> saga = sagas.savePackage(orderNumber, state);
        if (saga.isEmpty()) {
            log.warn("The WMS sent {} for {}, but we do not know this order", status, orderNumber);
        } else if (saga.get().confirmed()) {
            sendPackage(saga.get().orderId(), orderNumber, state);
        }
    }

    private void sendPackage(UUID orderId, String orderNumber, PackageState state) {
        send("package.status.changed", orderId,
                new PackageChanged(orderNumber, state.packageNumber(), state.packageStatus()));
    }

    private void send(String type, UUID orderId, Object data) {
        outbox.add(type, orderId, sagas.nextSequence(orderId), data);
    }
}
