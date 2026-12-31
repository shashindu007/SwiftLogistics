package lk.swiftlogistics.order.orders;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class OrderRepository {

    private static final String ORDER_COLUMNS = """
            id, order_number, product, quantity, weight_grams, recipient_name, address,
            latitude, longitude, priority, note, status, created_at
            """;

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
}
