-- Events that must reach RabbitMQ. An event is saved in the same transaction as its order.
CREATE TABLE outbox (
    event_id   uuid        PRIMARY KEY,
    order_id   uuid        NOT NULL REFERENCES client_order (id),
    type       varchar(50) NOT NULL,
    payload    text        NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    -- Empty until RabbitMQ confirms that a queue has the event.
    sent_at    timestamptz
);

-- Only the waiting events are in this index, so it stays small when the table grows.
CREATE INDEX outbox_unsent ON outbox (created_at, event_id) WHERE sent_at IS NULL;
