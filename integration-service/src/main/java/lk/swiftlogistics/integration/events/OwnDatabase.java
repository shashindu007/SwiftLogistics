package lk.swiftlogistics.integration.events;

import java.time.Duration;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Knows if the database of this service works. {@link OrderReceivedListener} uses it after an error. */
@Component
class OwnDatabase {

    private static final Duration PAUSE = Duration.ofSeconds(2);

    private final JdbcClient jdbc;

    OwnDatabase(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Waits 2 seconds, and longer while the database is down. */
    void waitUntilItAnswers() throws InterruptedException {
        do {
            Thread.sleep(PAUSE);
        } while (!answers());
    }

    private boolean answers() {
        try {
            jdbc.sql("SELECT 1").query(Integer.class).single();
            return true;
        } catch (DataAccessException exception) {
            return false;
        }
    }
}
