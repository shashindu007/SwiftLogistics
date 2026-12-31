package lk.swiftlogistics.order.orders;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Numbers are Integer and Double, not int and double. A missing int would silently become 0.
 * The position only has to be a possible one. If it is outside the delivery area, the ROS refuses it.
 */
record NewOrderRequest(
        @NotBlank @Size(max = 200) String product,
        @NotNull @Min(1) @Max(1000) Integer quantity,
        @NotNull @Min(1) @Max(1_000_000) Integer weightGrams,
        @NotBlank @Size(max = 100) String recipientName,
        @NotBlank @Size(max = 300) String address,
        @NotNull @DecimalMin("-90") @DecimalMax("90") Double latitude,
        @NotNull @DecimalMin("-180") @DecimalMax("180") Double longitude,
        @NotNull Priority priority,
        @Size(max = 500) String note) {
}
