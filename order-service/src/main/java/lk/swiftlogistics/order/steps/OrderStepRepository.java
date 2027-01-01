package lk.swiftlogistics.order.steps;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class OrderStepRepository {

    /** Without a status, every step with a problem matches. */
    private static final String IS_PROBLEM =
            "problem_since IS NOT NULL AND (:status::text IS NULL OR order_step.status = :status)";

    private final JdbcClient jdbc;

    OrderStepRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Events can arrive in the wrong order, so an older one must not overwrite a newer one.
     * An event without a reference or an attempt keeps the old values, so the operator still sees them.
     * The time of the problem is the time of its first event. It is empty again when the step works.
     */
    void save(StepChange change) {
        OffsetDateTime problemSince = change.status().isProblem() ? change.occurredAt().atOffset(ZoneOffset.UTC) : null;
        jdbc.sql("""
                        INSERT INTO order_step (order_id, step, status, attempts, reference, last_error,
                                                problem_since, sequence)
                        VALUES (:orderId, :step, :status, coalesce(:attempt::int, 1), :reference, :error,
                                :problemSince, :sequence)
                        ON CONFLICT (order_id, step) DO UPDATE SET
                            status = excluded.status,
                            attempts = coalesce(:attempt::int, order_step.attempts),
                            reference = coalesce(excluded.reference, order_step.reference),
                            last_error = excluded.last_error,
                            problem_since = CASE WHEN excluded.problem_since IS NOT NULL
                                THEN coalesce(order_step.problem_since, excluded.problem_since) END,
                            sequence = excluded.sequence
                        WHERE order_step.sequence < excluded.sequence
                        """)
                .param("orderId", change.orderId())
                .param("step", change.step())
                .param("status", change.status().name())
                .param("attempt", change.attempt())
                .param("reference", change.reference())
                .param("error", change.error())
                .param("problemSince", problemSince)
                .param("sequence", change.sequence())
                .update();
    }

    // ---- what the operator sees

    /** The oldest problem comes first. The id and the step decide when two have the same time. */
    List<ProblemPage.Problem> listProblems(String status, int limit, long offset) {
        return jdbc.sql("""
                        SELECT order_id, order_number, step, order_step.status, attempts, reference,
                               last_error AS error, problem_since
                        FROM order_step JOIN client_order ON client_order.id = order_step.order_id
                        WHERE
                        """ + IS_PROBLEM + """
                         ORDER BY problem_since, order_id, step
                        LIMIT :limit OFFSET :offset
                        """)
                .param("status", status)
                .param("limit", limit)
                .param("offset", offset)
                .query(ProblemPage.Problem.class)
                .list();
    }

    long countProblems(String status) {
        return jdbc.sql("SELECT count(*) FROM order_step WHERE " + IS_PROBLEM)
                .param("status", status)
                .query(Long.class)
                .single();
    }

    /** In the order in which the platform works: CMS, WMS, ROS. */
    List<Saga.Step> findSteps(UUID orderId) {
        return jdbc.sql("""
                        SELECT step, status, attempts, reference, last_error AS error, problem_since
                        FROM order_step WHERE order_id = :orderId
                        ORDER BY array_position(ARRAY['CMS', 'WMS', 'ROS'], step::text)
                        """)
                .param("orderId", orderId)
                .query(Saga.Step.class)
                .list();
    }

    List<Saga.Restart> findRestarts(UUID orderId) {
        return jdbc.sql("""
                        SELECT name AS operator, requested_at
                        FROM saga_restart JOIN app_user ON app_user.id = saga_restart.operator_id
                        WHERE order_id = :orderId ORDER BY requested_at
                        """)
                .param("orderId", orderId)
                .query(Saga.Restart.class)
                .list();
    }

    Optional<String> findOrderNumber(UUID orderId) {
        return jdbc.sql("SELECT order_number FROM client_order WHERE id = :orderId")
                .param("orderId", orderId)
                .query(String.class)
                .optional();
    }

    // ---- restart

    /** The number of the event that said NEEDS_ATTENTION, or nothing when the order does not need an operator. */
    Optional<Integer> findAttentionSequence(UUID orderId) {
        return jdbc.sql("""
                        SELECT sequence FROM order_step
                        WHERE order_id = :orderId AND status = 'NEEDS_ATTENTION'
                        ORDER BY sequence DESC LIMIT 1
                        """)
                .param("orderId", orderId)
                .query(Integer.class)
                .optional();
    }

    /** Returns false when somebody answered this event before. */
    boolean saveRestart(UUID orderId, int sequence, UUID operatorId) {
        return jdbc.sql("""
                        INSERT INTO saga_restart (order_id, sequence, operator_id)
                        VALUES (:orderId, :sequence, :operatorId)
                        ON CONFLICT (order_id, sequence) DO NOTHING
                        """)
                .param("orderId", orderId)
                .param("sequence", sequence)
                .param("operatorId", operatorId)
                .update() == 1;
    }
}
