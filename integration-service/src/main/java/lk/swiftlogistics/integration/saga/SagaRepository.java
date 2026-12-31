package lk.swiftlogistics.integration.saga;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class SagaRepository {

    private final JdbcClient jdbc;

    SagaRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Returns false when this order already has a saga. */
    boolean insert(DeliveryOrder order) {
        return jdbc.sql("""
                        INSERT INTO saga (order_id, order_number, client_id, product, quantity, weight_grams,
                                          recipient_name, address, latitude, longitude)
                        VALUES (:orderId, :orderNumber, :clientId, :product, :quantity, :weightGrams,
                                :recipientName, :address, :latitude, :longitude)
                        ON CONFLICT (order_id) DO NOTHING
                        """)
                .paramSource(order)
                .update() == 1;
    }
}
