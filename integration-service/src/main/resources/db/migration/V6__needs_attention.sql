-- After too many failed undo attempts, a person must look at the saga. The runner does not touch it any more.
ALTER TABLE saga
    DROP CONSTRAINT saga_status_known,
    ADD CONSTRAINT saga_status_known
        CHECK (status IN ('RUNNING', 'CONFIRMED', 'UNDOING', 'REJECTED', 'NEEDS_ATTENTION')),
    DROP CONSTRAINT saga_rejected_has_reason,
    ADD CONSTRAINT saga_rejected_has_reason
        CHECK (status NOT IN ('UNDOING', 'REJECTED', 'NEEDS_ATTENTION') OR reject_reason IS NOT NULL);
