-- The state of each step. After a crash, the saga continues with the first step that is not DONE.
CREATE TABLE saga_step (
    order_id   uuid         NOT NULL REFERENCES saga (order_id),
    -- The name of the system: CMS, WMS or ROS.
    step       varchar(10)  NOT NULL,
    status     varchar(10)  NOT NULL DEFAULT 'RUNNING',
    attempts   integer      NOT NULL DEFAULT 1,
    -- The number that the other system gave to the order, for example CMS-5001.
    reference  varchar(50),
    last_error varchar(500),

    PRIMARY KEY (order_id, step),
    CONSTRAINT saga_step_status_known CHECK (status IN ('RUNNING', 'DONE')),
    CONSTRAINT saga_step_done_has_reference CHECK (status <> 'DONE' OR reference IS NOT NULL)
);

-- Counts the events of an order. Number 1 is order.received, from order-service.
ALTER TABLE saga ADD COLUMN last_sequence integer NOT NULL DEFAULT 1;

-- Events that must reach RabbitMQ. An event is saved in the same transaction as the change of the saga.
CREATE TABLE outbox (
    event_id   uuid        PRIMARY KEY,
    order_id   uuid        NOT NULL REFERENCES saga (order_id),
    type       varchar(50) NOT NULL,
    payload    text        NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    -- Empty until RabbitMQ confirms that a queue has the event.
    sent_at    timestamptz
);

-- Only the waiting events are in this index, so it stays small when the table grows.
CREATE INDEX outbox_unsent ON outbox (created_at, event_id) WHERE sent_at IS NULL;
