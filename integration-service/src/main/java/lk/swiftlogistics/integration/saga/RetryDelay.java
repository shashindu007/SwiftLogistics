package lk.swiftlogistics.integration.saga;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

/**
 * How long we wait after a failed attempt: 2, 4, 8, 16, 32 and then always 45 seconds.
 * A short problem is over soon. In a long one, we do not send thousands of useless requests.
 */
public final class RetryDelay {

    private static final int LONGEST_SECONDS = 45;
    /** Up to 20 % more. Otherwise all orders that failed together would come back at the same moment. */
    private static final double RANDOM_PART = 0.2;

    private RetryDelay() {
    }

    public static Duration afterAttempt(int attempt) {
        double seconds = Math.min(Math.pow(2, attempt), LONGEST_SECONDS);
        double withRandomPart = seconds * (1 + ThreadLocalRandom.current().nextDouble(RANDOM_PART));
        return Duration.ofMillis(Math.round(withRandomPart * 1000));
    }
}
