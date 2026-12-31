package lk.swiftlogistics.integration.outbox;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class OutboxRepository {

    record WaitingEvent(UUID eventId, String type, String payload) {
    }

    private final JdbcClient jdbc;

    OutboxRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void insert(UUID eventId, UUID orderId, String type, String payload) {
        jdbc.sql("""
                        INSERT INTO outbox (event_id, order_id, type, payload)
                        VALUES (:eventId, :orderId, :type, :payload)
                        """)
                .param("eventId", eventId)
                .param("orderId", orderId)
                .param("type", type)
                .param("payload", payload)
                .update();
    }

    /**
     * Oldest first. FOR UPDATE keeps the rows for this transaction. SKIP LOCKED takes only rows
     * that no other copy of the service is sending right now.
     */
    List<WaitingEvent> lockUnsent(int limit) {
        return jdbc.sql("""
                        SELECT event_id, type, payload FROM outbox
                        WHERE sent_at IS NULL
                        ORDER BY created_at, event_id
                        LIMIT :limit
                        FOR UPDATE SKIP LOCKED
                        """)
                .param("limit", limit)
                .query(WaitingEvent.class)
                .list();
    }

    void markSent(List<UUID> eventIds) {
        if (eventIds.isEmpty()) {
            return;
        }
        jdbc.sql("UPDATE outbox SET sent_at = now() WHERE event_id IN (:eventIds)")
                .param("eventIds", eventIds)
                .update();
    }
}
