-- What the warehouse says about the package. order-service hears it only after all three systems have the order.
-- text has no limit: a value that is too long would fail again and again, and stop all later events of the WMS.
ALTER TABLE saga
    ADD COLUMN package_number text,
    ADD COLUMN package_status text;

-- The oldest event is sent first. now() is the start of the transaction, so two events of one transaction had
-- the same time. clock_timestamp() is the real time, so they keep their order.
ALTER TABLE outbox ALTER COLUMN created_at SET DEFAULT clock_timestamp();
