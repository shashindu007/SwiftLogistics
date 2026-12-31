package lk.swiftlogistics.integration.saga;

import java.util.UUID;

/** The part of an order that the CMS, the WMS and the ROS need. */
public record DeliveryOrder(
        UUID orderId,
        String orderNumber,
        UUID clientId,
        String product,
        int quantity,
        int weightGrams,
        String recipientName,
        String address,
        double latitude,
        double longitude) {

    /** The other systems use this key to see that a repeated request is not a new order. */
    public String requestKey(String system) {
        return orderNumber + "-" + system;
    }
}
