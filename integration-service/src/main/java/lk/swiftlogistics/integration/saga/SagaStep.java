package lk.swiftlogistics.integration.saga;

import java.util.Optional;

/**
 * One step of the saga: bring the order to one other system, or cancel it there.
 * The saga does not know which system is behind a step. So a new system needs only a new class.
 */
public interface SagaStep {

    /** The name of the system, for example CMS. */
    String name();

    /**
     * Sends the order and returns the reference that the other system gives it, for example CMS-5001.
     * It can be called more than once for the same order, and the reference is always the same.
     *
     * @throws StepRefusedException the system refuses this order, and trying again will never help.
     *                              Every other exception means: it can work later.
     */
    String execute(DeliveryOrder order);

    /**
     * Cancels the order in the other system. When this system does not know the order, there is nothing to do.
     * It asks with the order number, because we have no reference when the answer of "execute" was lost.
     * It can be called more than once for the same order. Every exception means: it can work later.
     */
    void undo(DeliveryOrder order);

    /**
     * Asks the other system and returns its reference when the order is active there.
     * Nothing means: this system does not know the order, or the order is cancelled.
     * Every exception means: we could not ask, so we do not know.
     */
    Optional<String> find(String orderNumber);
}
