package lk.swiftlogistics.order.orders;

import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class OrderRepository {

    private static final String ORDER_COLUMNS = """
            id, order_number, product, quantity, weight_grams, recipient_name, address,
            latitude, longitude, priority, note, status, rejection_reason, created_at,
            status IN ('DELIVERED', 'DELIVERY_FAILED')
                AND EXISTS (SELECT 1 FROM delivery_proof WHERE order_id = client_order.id) AS has_proof
            """;

    /** The owner check. An operator sees every order, and everybody else sees only their own. */
    private static final String VISIBLE_TO_USER = "(:isOperator OR owner_id = :userId)";

    /** An idempotency key that was used before, and the order it created. */
    record UsedKey(String requestHash, UUID orderId) {
    }

    private final JdbcClient jdbc;

    OrderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Saves the key and returns the id for the new order. Returns nothing when the key was used before.
     * If another request is saving the same key right now, PostgreSQL waits until that request is finished.
     */
    Optional<UUID> saveKey(UUID ownerId, String key, String requestHash) {
        return jdbc.sql("""
                        INSERT INTO idempotency_key (owner_id, key, request_hash)
                        VALUES (:ownerId, :key, :requestHash)
                        ON CONFLICT (owner_id, key) DO NOTHING
                        RETURNING order_id
                        """)
                .param("ownerId", ownerId)
                .param("key", key)
                .param("requestHash", requestHash)
                .query(UUID.class)
                .optional();
    }

    UsedKey findKey(UUID ownerId, String key) {
        return jdbc.sql("""
                        SELECT request_hash, order_id FROM idempotency_key
                        WHERE owner_id = :ownerId AND key = :key
                        """)
                .param("ownerId", ownerId)
                .param("key", key)
                .query(UsedKey.class)
                .single();
    }

    Order insert(UUID id, UUID ownerId, NewOrderRequest order) {
        return jdbc.sql("""
                        INSERT INTO client_order (id, owner_id, product, quantity, weight_grams,
                                                  recipient_name, address, latitude, longitude, priority, note)
                        VALUES (:id, :ownerId, :product, :quantity, :weightGrams,
                                :recipientName, :address, :latitude, :longitude, :priority, :note)
                        RETURNING
                        """ + ORDER_COLUMNS)
                .param("id", id)
                .param("ownerId", ownerId)
                .param("product", order.product())
                .param("quantity", order.quantity())
                .param("weightGrams", order.weightGrams())
                .param("recipientName", order.recipientName())
                .param("address", order.address())
                .param("latitude", order.latitude())
                .param("longitude", order.longitude())
                .param("priority", order.priority().name())
                .param("note", order.note())
                .query(Order.class)
                .single();
    }

    Order get(UUID id) {
        return jdbc.sql("SELECT " + ORDER_COLUMNS + " FROM client_order WHERE id = :id")
                .param("id", id)
                .query(Order.class)
                .single();
    }

    // ---- events from integration-service

    /** Returns false when this event was saved before. */
    boolean saveEvent(IntegrationEvent event, String payload) {
        return jdbc.sql("""
                        INSERT INTO order_event (event_id, order_id, sequence, type, occurred_at, payload)
                        VALUES (:eventId, :orderId, :sequence, :type, :occurredAt, :payload)
                        ON CONFLICT (event_id) DO NOTHING
                        """)
                .param("eventId", event.eventId())
                .param("orderId", event.orderId())
                .param("sequence", event.sequence())
                .param("type", event.type())
                .param("occurredAt", event.occurredAt().atOffset(ZoneOffset.UTC))
                .param("payload", payload)
                .update() == 1;
    }

    /**
     * Until the end of the transaction, nobody else can change the status of this order.
     * NO KEY: saveEvent already holds a weak lock on the order, because of the foreign key. FOR UPDATE does not fit
     * together with this lock. Two events of one order at the same moment would then wait for each other.
     */
    OrderStatus lockStatus(UUID id) {
        return jdbc.sql("SELECT status FROM client_order WHERE id = :id FOR NO KEY UPDATE")
                .param("id", id)
                .query(OrderStatus.class)
                .single();
    }

    void saveStatus(UUID id, OrderStatus status) {
        jdbc.sql("UPDATE client_order SET status = :status WHERE id = :id")
                .param("id", id)
                .param("status", status.name())
                .update();
    }

    /** For an event that this service creates itself. Only after lockStatus, so two events never get the same number. */
    int nextSequence(UUID orderId) {
        return jdbc.sql("SELECT coalesce(max(sequence), 1) + 1 FROM order_event WHERE order_id = :orderId")
                .param("orderId", orderId)
                .query(Integer.class)
                .single();
    }

    void saveReferences(UUID id, Map<String, String> references) {
        jdbc.sql("""
                        UPDATE client_order SET cms_reference = :cms, wms_reference = :wms, ros_reference = :ros
                        WHERE id = :id
                        """)
                .param("id", id)
                .param("cms", references.get("CMS"))
                .param("wms", references.get("WMS"))
                .param("ros", references.get("ROS"))
                .update();
    }

    void saveRejectionReason(UUID id, String reason) {
        jdbc.sql("UPDATE client_order SET rejection_reason = :reason WHERE id = :id")
                .param("id", id)
                .param("reason", reason)
                .update();
    }

    // ---- what the users see

    /** Returns nothing when the order does not exist, and also when this user must not see it. */
    Optional<Order> findVisible(UUID id, UUID userId, boolean isOperator) {
        return jdbc.sql("SELECT " + ORDER_COLUMNS + " FROM client_order WHERE id = :id AND " + VISIBLE_TO_USER)
                .param("id", id)
                .param("userId", userId)
                .param("isOperator", isOperator)
                .query(Order.class)
                .optional();
    }

    /** The content of all events of one order. By their number, because they can arrive in the wrong order. */
    List<String> findEvents(UUID orderId) {
        return jdbc.sql("SELECT payload FROM order_event WHERE order_id = :orderId ORDER BY sequence")
                .param("orderId", orderId)
                .query(String.class)
                .list();
    }

    /** Newest first. The id decides when two orders have the same time, so the pages never mix. */
    List<Order> listVisible(UUID userId, boolean isOperator, int limit, long offset) {
        return jdbc.sql("SELECT " + ORDER_COLUMNS + " FROM client_order WHERE " + VISIBLE_TO_USER + """
                         ORDER BY created_at DESC, id DESC
                        LIMIT :limit OFFSET :offset
                        """)
                .param("userId", userId)
                .param("isOperator", isOperator)
                .param("limit", limit)
                .param("offset", offset)
                .query(Order.class)
                .list();
    }

    long countVisible(UUID userId, boolean isOperator) {
        return jdbc.sql("SELECT count(*) FROM client_order WHERE " + VISIBLE_TO_USER)
                .param("userId", userId)
                .param("isOperator", isOperator)
                .query(Long.class)
                .single();
    }
}
