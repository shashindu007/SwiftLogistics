-- When a system refuses an order, its saga is UNDOING while we cancel the finished steps, and then REJECTED.
ALTER TABLE saga
    ADD COLUMN reject_reason varchar(500),
    DROP CONSTRAINT saga_status_known,
    ADD CONSTRAINT saga_status_known CHECK (status IN ('RUNNING', 'CONFIRMED', 'UNDOING', 'REJECTED')),
    ADD CONSTRAINT saga_rejected_has_reason
        CHECK (status NOT IN ('UNDOING', 'REJECTED') OR reject_reason IS NOT NULL);

ALTER TABLE saga_step
    ADD COLUMN undo_attempts integer NOT NULL DEFAULT 0,
    DROP CONSTRAINT saga_step_status_known,
    ADD CONSTRAINT saga_step_status_known CHECK (status IN ('RUNNING', 'DONE', 'REFUSED', 'UNDONE'));

-- A saga that is UNDOING is also unfinished work.
DROP INDEX saga_due;
CREATE INDEX saga_due ON saga (next_attempt_at) WHERE status IN ('RUNNING', 'UNDOING');
