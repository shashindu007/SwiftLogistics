package lk.swiftlogistics.order.deadletters;

import java.time.Instant;
import java.util.UUID;

/**
 * A message that a service could not handle. The content is only the beginning of a long message,
 * and the size is the number of all its bytes.
 */
record DeadLetter(UUID id, String queue, String reason, String content, int size, int times, Instant arrivedAt) {
}
