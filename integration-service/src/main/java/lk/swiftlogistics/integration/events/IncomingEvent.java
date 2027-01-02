package lk.swiftlogistics.integration.events;

/** An event that we read. */
interface IncomingEvent {

    /** Only for the log, for example ORD-1042. */
    String name();
}
