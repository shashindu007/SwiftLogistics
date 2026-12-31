package lk.swiftlogistics.order.account;

import jakarta.validation.constraints.NotNull;

record LoginRequest(@NotNull String email, @NotNull String password) {
}
