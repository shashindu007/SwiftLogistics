package lk.swiftlogistics.integration.comparison;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class ComparisonRepository {

    private final JdbcClient jdbc;

    ComparisonRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * One row for each order and each system, also for a system that the saga never reached.
     * One query sees one moment. With two queries, an order that changes between them could be in none of the results.
     */
    List<Expectation> findSince(OffsetDateTime since, Collection<String> systems) {
        return jdbc.sql("""
                        SELECT saga.order_number, saga.status AS saga_status, system, saga_step.reference
                        FROM saga
                        CROSS JOIN string_to_table(:systems, ',') AS system
                        LEFT JOIN saga_step ON saga_step.order_id = saga.order_id AND saga_step.step = system
                        WHERE saga.created_at >= :since
                        ORDER BY saga.created_at, saga.order_number
                        """)
                .param("systems", String.join(",", systems))
                .param("since", since)
                .query(Expectation.class)
                .list();
    }
}
