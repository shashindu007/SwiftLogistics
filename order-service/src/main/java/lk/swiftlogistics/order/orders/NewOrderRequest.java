package lk.swiftlogistics.order.orders;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Numbers are Integer and Double, not int and double. A missing int would silently become 0.
 * The position only has to be a possible one. If it is outside the delivery area, the ROS refuses it.
 * The CMS gets three of the texts as XML, and XML cannot carry every character. Without the pattern, an order with
 * such a character would be accepted here, but it could never reach the CMS.
 */
record NewOrderRequest(
        @NotBlank @Size(max = 200) @Pattern(regexp = XML_TEXT, message = NOT_ALLOWED) String product,
        @NotNull @Min(1) @Max(1000) Integer quantity,
        @NotNull @Min(1) @Max(1_000_000) Integer weightGrams,
        @NotBlank @Size(max = 100) @Pattern(regexp = XML_TEXT, message = NOT_ALLOWED) String recipientName,
        @NotBlank @Size(max = 300) @Pattern(regexp = XML_TEXT, message = NOT_ALLOWED) String address,
        @NotNull @DecimalMin("-90") @DecimalMax("90") Double latitude,
        @NotNull @DecimalMin("-180") @DecimalMax("180") Double longitude,
        @NotNull Priority priority,
        @Size(max = 500) String note) {

    /** Tabs, line breaks and every other character of XML 1.0. Not in it: for example the control character 0x01. */
    private static final String XML_TEXT = "[\\t\\n\\r\\x20-\\uD7FF\\uE000-\\uFFFD\\x{10000}-\\x{10FFFF}]*";
    private static final String NOT_ALLOWED = "has a character that is not allowed";
}
