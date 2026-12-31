package lk.swiftlogistics.simulator.ros;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

record Vehicle(@NotBlank String id, @NotNull @Min(1) Long maxWeightGrams) {
}
