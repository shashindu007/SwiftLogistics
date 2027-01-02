package lk.swiftlogistics.order.orders;

import java.time.Instant;
import java.util.UUID;

public record Order(
        UUID id,
        String orderNumber,
        String product,
        int quantity,
        int weightGrams,
        String recipientName,
        String address,
        double latitude,
        double longitude,
        Priority priority,
        String note,
        OrderStatus status,
        String rejectionReason,
        Instant createdAt) {
}
