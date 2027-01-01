package lk.swiftlogistics.integration.saga;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class SagaRepository {

    private record FinishedStep(String step, String reference) {
    }

    /** The saga to which a package belongs. */
    record PackageOwner(UUID orderId, boolean confirmed) {
    }

    /** What the warehouse said last about a package. */
    record PackageState(String packageNumber, String packageStatus) {
    }

    private final JdbcClient jdbc;

    SagaRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // ---- saga

    /**
     * Returns false when the order id or the order number already has a saga.
     * ON CONFLICT names no column, so it covers both unique rules. With only the order id, the other rule
     * could still fail when the same order comes twice at the same moment.
     */
    boolean insert(DeliveryOrder order) {
        return jdbc.sql("""
                        INSERT INTO saga (order_id, order_number, client_id, product, quantity, weight_grams,
                                          recipient_name, address, latitude, longitude)
                        VALUES (:orderId, :orderNumber, :clientId, :product, :quantity, :weightGrams,
                                :recipientName, :address, :latitude, :longitude)
                        ON CONFLICT DO NOTHING
                        """)
                .paramSource(order)
                .update() == 1;
    }

    /**
     * Takes unfinished sagas and reserves them for 30 seconds, by moving their next attempt into the future.
     * When this copy of the service crashes, another copy takes them after this time.
     * SKIP LOCKED: two copies that ask at the same moment get different sagas.
     */
    List<DeliveryOrder> reserveDue(int limit) {
        return jdbc.sql("""
                        WITH due AS (
                            SELECT order_id FROM saga
                            WHERE status IN ('RUNNING', 'UNDOING') AND next_attempt_at <= now()
                            ORDER BY next_attempt_at
                            LIMIT :limit
                            FOR UPDATE SKIP LOCKED
                        )
                        UPDATE saga SET next_attempt_at = now() + interval '30 seconds'
                        FROM due WHERE saga.order_id = due.order_id
                        RETURNING saga.*
                        """)
                .param("limit", limit)
                .query(DeliveryOrder.class)
                .list();
    }

    /** Nobody else works on this saga before the time is over. */
    void waitFor(UUID orderId, Duration time) {
        jdbc.sql("UPDATE saga SET next_attempt_at = now() + make_interval(secs => :seconds) WHERE order_id = :orderId")
                .param("orderId", orderId)
                .param("seconds", time.toMillis() / 1000.0)
                .update();
    }

    /** Returns false when the saga was confirmed before. */
    boolean confirm(UUID orderId) {
        return jdbc.sql("UPDATE saga SET status = 'CONFIRMED' WHERE order_id = :orderId AND status = 'RUNNING'")
                .param("orderId", orderId)
                .update() == 1;
    }

    /** From now on, the saga only goes back. */
    void startUndo(UUID orderId, String reason) {
        jdbc.sql("""
                        UPDATE saga SET status = 'UNDOING', reject_reason = left(:reason, 500), next_attempt_at = now()
                        WHERE order_id = :orderId AND status = 'RUNNING'
                        """)
                .param("orderId", orderId)
                .param("reason", reason)
                .update();
    }

    boolean isUndoing(UUID orderId) {
        return jdbc.sql("SELECT status = 'UNDOING' FROM saga WHERE order_id = :orderId")
                .param("orderId", orderId)
                .query(Boolean.class)
                .single();
    }

    /** Nobody works on this saga until an operator starts it again. Returns false when it is not UNDOING. */
    boolean stopUndo(UUID orderId) {
        return jdbc.sql("UPDATE saga SET status = 'NEEDS_ATTENTION' WHERE order_id = :orderId AND status = 'UNDOING'")
                .param("orderId", orderId)
                .update() == 1;
    }

    /**
     * Returns false when the saga does not need attention, or when it needs it again because of a later problem.
     * So an old request, or the same one twice, changes nothing.
     */
    boolean restartUndo(UUID orderId, int sequence) {
        return jdbc.sql("""
                        UPDATE saga SET status = 'UNDOING', next_attempt_at = now()
                        WHERE order_id = :orderId AND status = 'NEEDS_ATTENTION' AND last_sequence = :sequence
                        """)
                .param("orderId", orderId)
                .param("sequence", sequence)
                .update() == 1;
    }

    /** Returns the reason, or nothing when the saga was rejected before. */
    Optional<String> reject(UUID orderId) {
        return jdbc.sql("""
                        UPDATE saga SET status = 'REJECTED' WHERE order_id = :orderId AND status = 'UNDOING'
                        RETURNING reject_reason
                        """)
                .param("orderId", orderId)
                .query(String.class)
                .optional();
    }

    Optional<UUID> findOrderId(String orderNumber) {
        return jdbc.sql("SELECT order_id FROM saga WHERE order_number = :orderNumber")
                .param("orderNumber", orderNumber)
                .query(UUID.class)
                .optional();
    }

    /**
     * Saves what the warehouse says, and returns the saga, or nothing when we do not know the order.
     * This method and {@link #confirm} change the same row, so PostgreSQL runs them one after the other.
     * The second one always sees the result of the first one, and no package is forgotten between them.
     */
    Optional<PackageOwner> savePackage(String orderNumber, PackageState state) {
        return jdbc.sql("""
                        UPDATE saga SET package_number = :packageNumber, package_status = :packageStatus
                        WHERE order_number = :orderNumber
                        RETURNING order_id, status = 'CONFIRMED' AS confirmed
                        """)
                .param("orderNumber", orderNumber)
                .param("packageNumber", state.packageNumber())
                .param("packageStatus", state.packageStatus())
                .query(PackageOwner.class)
                .optional();
    }

    /** Returns nothing when the warehouse has not packed the package yet. */
    Optional<PackageState> findPackage(UUID orderId) {
        return jdbc.sql("""
                        SELECT package_number, package_status FROM saga
                        WHERE order_id = :orderId AND package_status IS NOT NULL
                        """)
                .param("orderId", orderId)
                .query(PackageState.class)
                .optional();
    }

    int nextSequence(UUID orderId) {
        return jdbc.sql("""
                        UPDATE saga SET last_sequence = last_sequence + 1
                        WHERE order_id = :orderId RETURNING last_sequence
                        """)
                .param("orderId", orderId)
                .query(Integer.class)
                .single();
    }

    // ---- steps

    /** Returns the number of this attempt, or nothing when the step is already done. */
    Optional<Integer> startStep(UUID orderId, String step) {
        return jdbc.sql("""
                        INSERT INTO saga_step (order_id, step) VALUES (:orderId, :step)
                        ON CONFLICT (order_id, step) DO UPDATE SET attempts = saga_step.attempts + 1
                            WHERE saga_step.status = 'RUNNING'
                        RETURNING attempts
                        """)
                .param("orderId", orderId)
                .param("step", step)
                .query(Integer.class)
                .optional();
    }

    /** Returns false when the step was finished before. */
    boolean finishStep(UUID orderId, String step, String reference) {
        return jdbc.sql("""
                        UPDATE saga_step SET status = 'DONE', reference = :reference, last_error = NULL
                        WHERE order_id = :orderId AND step = :step AND status = 'RUNNING'
                        """)
                .param("orderId", orderId)
                .param("step", step)
                .param("reference", reference)
                .update() == 1;
    }

    /** Returns the number of attempts until now, or nothing when the step is already done. */
    Optional<Integer> saveError(UUID orderId, String step, String error) {
        return jdbc.sql("""
                        UPDATE saga_step SET last_error = left(:error, 500)
                        WHERE order_id = :orderId AND step = :step AND status = 'RUNNING'
                        RETURNING attempts
                        """)
                .param("orderId", orderId)
                .param("step", step)
                .param("error", error)
                .query(Integer.class)
                .optional();
    }

    /** Returns false when the step was finished before. */
    boolean refuseStep(UUID orderId, String step, String reason) {
        return jdbc.sql("""
                        UPDATE saga_step SET status = 'REFUSED', last_error = left(:reason, 500)
                        WHERE order_id = :orderId AND step = :step AND status = 'RUNNING'
                        """)
                .param("orderId", orderId)
                .param("step", step)
                .param("reason", reason)
                .update() == 1;
    }

    /**
     * Every step that was started, also the one that was refused. An earlier attempt of this step can be saved
     * in the other system, although its answer was lost.
     */
    List<String> stepsToUndo(UUID orderId) {
        return jdbc.sql("SELECT step FROM saga_step WHERE order_id = :orderId AND status <> 'UNDONE'")
                .param("orderId", orderId)
                .query(String.class)
                .list();
    }

    void countUndoAttempt(UUID orderId, String step) {
        jdbc.sql("UPDATE saga_step SET undo_attempts = undo_attempts + 1 WHERE order_id = :orderId AND step = :step")
                .param("orderId", orderId)
                .param("step", step)
                .update();
    }

    void forgetUndoAttempts(UUID orderId) {
        jdbc.sql("UPDATE saga_step SET undo_attempts = 0 WHERE order_id = :orderId AND status <> 'UNDONE'")
                .param("orderId", orderId)
                .update();
    }

    /** Returns the number of undo attempts until now, or nothing when the step is already undone. */
    Optional<Integer> saveUndoError(UUID orderId, String step, String error) {
        return jdbc.sql("""
                        UPDATE saga_step SET last_error = left(:error, 500)
                        WHERE order_id = :orderId AND step = :step AND status <> 'UNDONE'
                        RETURNING undo_attempts
                        """)
                .param("orderId", orderId)
                .param("step", step)
                .param("error", error)
                .query(Integer.class)
                .optional();
    }

    /** Returns false when the step was undone before. */
    boolean finishUndo(UUID orderId, String step) {
        return jdbc.sql("""
                        UPDATE saga_step SET status = 'UNDONE', last_error = NULL
                        WHERE order_id = :orderId AND step = :step AND status <> 'UNDONE'
                        """)
                .param("orderId", orderId)
                .param("step", step)
                .update() == 1;
    }

    /** The finished steps and their references, for example CMS and CMS-5001. */
    Map<String, String> references(UUID orderId) {
        return jdbc.sql("SELECT step, reference FROM saga_step WHERE order_id = :orderId AND status = 'DONE'")
                .param("orderId", orderId)
                .query(FinishedStep.class)
                // Not stream() alone: it would keep the database connection until somebody closes it.
                .list().stream()
                .collect(Collectors.toMap(FinishedStep::step, FinishedStep::reference));
    }
}
