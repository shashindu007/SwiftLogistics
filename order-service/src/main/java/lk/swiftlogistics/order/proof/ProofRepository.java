package lk.swiftlogistics.order.proof;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class ProofRepository {

    private final JdbcClient jdbc;

    ProofRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void save(UUID orderId, UUID driverId, Picture picture) {
        jdbc.sql("""
                        INSERT INTO delivery_proof (order_id, driver_id, content_type, content)
                        VALUES (:orderId, :driverId, :contentType, :content)
                        ON CONFLICT (order_id) DO UPDATE
                        SET driver_id = excluded.driver_id, content_type = excluded.content_type,
                            content = excluded.content, created_at = excluded.created_at
                        """)
                .param("orderId", orderId)
                .param("driverId", driverId)
                .param("contentType", picture.contentType())
                .param("content", picture.content())
                .update();
    }

    /** Only after the stop is finished. Before that, the driver can still replace the picture. */
    Optional<Picture> findVisible(UUID orderId, UUID userId, boolean isOperator) {
        return jdbc.sql("""
                        SELECT content_type, content FROM delivery_proof
                        JOIN client_order ON client_order.id = delivery_proof.order_id
                        WHERE order_id = :orderId AND status IN ('DELIVERED', 'DELIVERY_FAILED')
                          AND (:isOperator OR owner_id = :userId)
                        """)
                .param("orderId", orderId)
                .param("userId", userId)
                .param("isOperator", isOperator)
                .query((row, number) -> new Picture(row.getString("content_type"), row.getBytes("content")))
                .optional();
    }
}
