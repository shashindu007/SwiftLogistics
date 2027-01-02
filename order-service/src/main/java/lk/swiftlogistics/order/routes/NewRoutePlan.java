package lk.swiftlogistics.order.routes;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** What the operator sends. The limit of 100 vehicles comes from the ROS. */
record NewRoutePlan(
        @NotNull LocalDate day,
        @NotEmpty @Size(max = 100) List<@NotNull @Valid Vehicle> vehicles) {

    /** There is no list of vehicles. A vehicle is "this driver, with so much weight, on this day". */
    record Vehicle(@NotNull UUID driverId, @NotNull @Min(1) @Max(100_000_000) Long maxWeightGrams) {
    }
}
