package lk.swiftlogistics.integration.events;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import lk.swiftlogistics.integration.saga.DeliveryOrder;

/** The event order.received. It has only the fields that we need. The contract is in contracts/events. */
record OrderReceived(@NotNull UUID orderId, @NotNull @Valid Data data) implements OrderEvent {

    record Data(
            @NotNull @Size(max = 20) @Pattern(regexp = "ORD-[0-9]+") String orderNumber,
            @NotNull UUID clientId,
            @NotBlank @Size(max = 200) String product,
            @NotNull @Min(1) Integer quantity,
            @NotNull @Min(1) Integer weightGrams,
            @NotBlank @Size(max = 100) String recipientName,
            @NotBlank @Size(max = 300) String address,
            @NotNull @Min(-90) @Max(90) Double latitude,
            @NotNull @Min(-180) @Max(180) Double longitude) {
    }

    @Override
    public String orderNumber() {
        return data.orderNumber;
    }

    DeliveryOrder toOrder() {
        return new DeliveryOrder(orderId, data.orderNumber, data.clientId, data.product, data.quantity,
                data.weightGrams, data.recipientName, data.address, data.latitude, data.longitude);
    }
}
