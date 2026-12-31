-- For the order list of one client, newest first. The id decides when two orders have the same time.
CREATE INDEX client_order_owner_newest ON client_order (owner_id, created_at DESC, id DESC);
