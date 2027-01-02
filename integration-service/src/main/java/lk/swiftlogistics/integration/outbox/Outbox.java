package lk.swiftlogistics.integration.outbox;

import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** Saves events that must reach the other services. {@link OutboxPublisher} sends them a moment later. */
@Component
public class Outbox {

    private static final int VERSION = 1;

    private final OutboxRepository events;
    private final JsonMapper json;

    Outbox(OutboxRepository events, JsonMapper json) {
        this.events = events;
        this.json = json;
    }

    /**
     * MANDATORY means: the caller must already have a transaction. So the event is saved together with
     * the change of the saga, or not at all. A call without a transaction is a mistake and fails at once.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void add(String type, UUID orderId, int sequence, Object data) {
        save(new Event(UUID.randomUUID(), type, VERSION, Instant.now(), orderId, sequence, data));
    }

    /** For an event about many orders. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void add(String type, Object data) {
        save(new Event(UUID.randomUUID(), type, VERSION, Instant.now(), null, null, data));
    }

    private void save(Event event) {
        events.insert(event.eventId(), event.orderId(), event.type(), json.writeValueAsString(event));
    }
}
