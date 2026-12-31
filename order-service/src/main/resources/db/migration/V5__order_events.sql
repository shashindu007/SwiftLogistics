-- The history of an order: every event that integration-service sent about it.
CREATE TABLE order_event (
    -- The primary key makes sure that the same event is saved only once.
    event_id    uuid        PRIMARY KEY,
    order_id    uuid        NOT NULL REFERENCES client_order (id),
    -- Counts the events of one order. Events can arrive in the wrong order.
    sequence    integer     NOT NULL,
    type        varchar(50) NOT NULL,
    occurred_at timestamptz NOT NULL,
    payload     text        NOT NULL
);

CREATE INDEX order_event_history ON order_event (order_id, sequence);

-- The numbers that the other systems gave to the order. Empty until the order is confirmed.
ALTER TABLE client_order
    ADD COLUMN cms_reference varchar(50),
    ADD COLUMN wms_reference varchar(50),
    ADD COLUMN ros_reference varchar(50);
