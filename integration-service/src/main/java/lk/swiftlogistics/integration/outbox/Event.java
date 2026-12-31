package lk.swiftlogistics.integration.outbox;

import java.time.Instant;
import java.util.UUID;

/** The outer part is the same for every event. Only the data is different for each type. */
record Event(UUID eventId, String type, int version, Instant occurredAt, UUID orderId, int sequence, Object data) {
}
