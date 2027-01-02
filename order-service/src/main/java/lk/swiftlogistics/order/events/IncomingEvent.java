package lk.swiftlogistics.order.events;

/** An event that we read. */
public interface IncomingEvent {

    /** Finds content that we cannot use, before we change anything. Then it throws an IllegalArgumentException. */
    void check();

    /** Only for the log. */
    String name();
}
