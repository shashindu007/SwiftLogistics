CREATE SEQUENCE order_number_seq START 1001;

CREATE TABLE client_order (
    id             uuid             PRIMARY KEY,
    order_number   varchar(20)      NOT NULL DEFAULT 'ORD-' || nextval('order_number_seq'),
    owner_id       uuid             NOT NULL REFERENCES app_user (id),
    product        varchar(200)     NOT NULL,
    quantity       integer          NOT NULL,
    weight_grams   integer          NOT NULL,
    recipient_name varchar(100)     NOT NULL,
    address        varchar(300)     NOT NULL,
    latitude       double precision NOT NULL,
    longitude      double precision NOT NULL,
    priority       varchar(10)      NOT NULL,
    note           varchar(500),
    status         varchar(20)      NOT NULL DEFAULT 'RECEIVED',
    created_at     timestamptz      NOT NULL DEFAULT now(),

    CONSTRAINT client_order_number_unique UNIQUE (order_number)
);

-- Remembers which key created which order. Two clients can use the same key.
CREATE TABLE idempotency_key (
    owner_id     uuid         NOT NULL REFERENCES app_user (id),
    key          varchar(100) NOT NULL,
    request_hash char(64)     NOT NULL,
    order_id     uuid         NOT NULL DEFAULT uuidv7(),
    created_at   timestamptz  NOT NULL DEFAULT now(),

    PRIMARY KEY (owner_id, key),
    -- The key is saved before its order, so this rule is checked at the end of the transaction.
    CONSTRAINT idempotency_key_order FOREIGN KEY (order_id) REFERENCES client_order (id)
        DEFERRABLE INITIALLY DEFERRED
);
