package lk.swiftlogistics.integration.outbox;

import java.time.Instant;
import java.util.UUID;

/**
 * The outer part is the same for every event. Only the data is different for each type.
 * An event about many orders has no order id and no sequence. Then both are left out of the JSON.
 */
record Event(UUID eventId, String type, int version, Instant occurredAt, UUID orderId, Integer sequence, Object data) {
}
