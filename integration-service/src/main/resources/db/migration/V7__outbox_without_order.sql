-- The answer to a route plan belongs to many orders, so it has no order id.
ALTER TABLE outbox ALTER COLUMN order_id DROP NOT NULL;
