package lk.swiftlogistics.order.routes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lk.swiftlogistics.order.orders.DeliveryFailure;
import lk.swiftlogistics.order.orders.OrderStatus;
import lk.swiftlogistics.order.orders.Priority;

/** What one driver must do today. The list is empty when there is no route. */
record DriverRoute(LocalDate day, List<Stop> stops) {

    /**
     * The note comes from the client, for example "ring twice". The reason is only there after a failed delivery.
     * hasProof: the driver has saved a photo or a signature.
     */
    record Stop(UUID orderId, String orderNumber, String recipientName, String address, double latitude,
                double longitude, String product, int quantity, int weightGrams, Priority priority, String note,
                OrderStatus status, DeliveryFailure reason, boolean hasProof, Instant finishedAt) {
    }
}
