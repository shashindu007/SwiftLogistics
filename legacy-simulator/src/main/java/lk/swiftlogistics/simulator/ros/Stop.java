package lk.swiftlogistics.simulator.ros;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** One delivery stop. */
record Stop(String stopId, Content content) {

    /** What the client sends. Two requests with equal content are the same stop. */
    record Content(
            @NotBlank @Size(max = 20) String orderNumber,
            @NotBlank @Size(max = 300) String address,
            @NotNull @Valid Position position,
            @NotNull @Min(1) Integer weightGrams) {
    }
}
