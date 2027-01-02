package lk.swiftlogistics.order.orders;

import java.time.Instant;
import java.util.UUID;

/** hasProof: the order is finished, and there is a photo or a signature of the driver. */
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
        boolean hasProof,
        Instant createdAt) {
}
