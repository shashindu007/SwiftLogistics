package lk.swiftlogistics.order.deadletters;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class DeadLetterRepository {

    /** A message can have many megabytes, but the operator needs only its beginning. */
    private static final int SHOWN_BYTES = 4000;

    /** What we need to send a message again. */
    record Content(String queue, byte[] content) {
    }

    private final JdbcClient jdbc;

    DeadLetterRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** The same message again gives no second row. It was perhaps sent again and failed again, so it is open again. */
    void save(String queue, String reason, byte[] content) {
        jdbc.sql("""
                        INSERT INTO dead_letter (queue, reason, content) VALUES (:queue, :reason, :content)
                        ON CONFLICT (queue, content_hash) DO UPDATE SET
                            reason = excluded.reason,
                            times = dead_letter.times + 1,
                            closed_at = NULL,
                            closed_by = NULL
                        """)
                .param("queue", queue)
                .param("reason", reason)
                .param("content", content)
                .update();
    }

    /** Oldest first. The id decides when two messages have the same time. */
    List<DeadLetter> listOpen(int limit, long offset) {
        return jdbc.sql("""
                        SELECT id, queue, reason, substring(content FOR :shownBytes) AS beginning,
                               length(content) AS size, times, arrived_at
                        FROM dead_letter WHERE closed_at IS NULL
                        ORDER BY arrived_at, id
                        LIMIT :limit OFFSET :offset
                        """)
                .param("shownBytes", SHOWN_BYTES)
                .param("limit", limit)
                .param("offset", offset)
                .query(this::toDeadLetter)
                .list();
    }

    /** Bytes that are not text become a question mark symbol. This is only for the screen. */
    private DeadLetter toDeadLetter(ResultSet row, int number) throws SQLException {
        return new DeadLetter(
                row.getObject("id", UUID.class),
                row.getString("queue"),
                row.getString("reason"),
                new String(row.getBytes("beginning"), StandardCharsets.UTF_8),
                row.getInt("size"),
                row.getInt("times"),
                row.getTimestamp("arrived_at").toInstant());
    }

    long countOpen() {
        return jdbc.sql("SELECT count(*) FROM dead_letter WHERE closed_at IS NULL").query(Long.class).single();
    }

    /** Returns nothing when the message does not exist, or when somebody closed it before. */
    Optional<Content> close(UUID id, UUID operatorId, boolean sentAgain) {
        return jdbc.sql("""
                        UPDATE dead_letter SET closed_at = now(), closed_by = :operatorId, sent_again = :sentAgain
                        WHERE id = :id AND closed_at IS NULL
                        RETURNING queue, content
                        """)
                .param("id", id)
                .param("operatorId", operatorId)
                .param("sentAgain", sentAgain)
                .query(Content.class)
                .optional();
    }

    boolean exists(UUID id) {
        return jdbc.sql("SELECT count(*) FROM dead_letter WHERE id = :id").param("id", id)
                .query(Long.class).single() == 1;
    }
}
