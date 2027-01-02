package lk.swiftlogistics.integration.saga;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RetryDelayTest {

    @ParameterizedTest
    @CsvSource({"1, 2", "2, 4", "3, 8", "4, 16", "5, 32", "6, 45", "7, 45", "100000, 45"})
    void theDelayGrowsUntil45Seconds(int attempt, int seconds) {
        for (int i = 0; i < 100; i++) {
            assertThat(RetryDelay.afterAttempt(attempt))
                    .isBetween(Duration.ofSeconds(seconds), Duration.ofMillis(seconds * 1200L));
        }
    }

    @Test
    void ordersThatFailedTogetherDoNotComeBackTogether() {
        assertThat(Stream.generate(() -> RetryDelay.afterAttempt(6)).limit(100).distinct().count()).isGreaterThan(50);
    }
}
