package lk.swiftlogistics.order.steps;

/** The state of an order in one of the three systems. The values are the same as in the event saga.step.changed. */
public enum StepStatus {

    /** The system is getting the order. */
    RUNNING,
    /** The system did not take the order. The platform tries it again by itself. */
    WAITING,
    DONE,
    /** The system does not accept the order. */
    REFUSED,
    /** The system did not cancel the order. The platform tries it again by itself. */
    UNDO_WAITING,
    /** The system did not cancel the order after many attempts. An operator must start it again. */
    NEEDS_ATTENTION,
    /** The order is cancelled in this system. */
    UNDONE;

    boolean isProblem() {
        return this == WAITING || this == UNDO_WAITING || this == NEEDS_ATTENTION;
    }
}
