package lk.swiftlogistics.order.account;

import java.util.UUID;

/** A user without the password hash, so it is safe to send this to the browser. */
public record Account(UUID id, String email, String name, Role role) {
}
