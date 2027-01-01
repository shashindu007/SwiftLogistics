-- Messages that a service could not handle. An operator sends them again or closes them.
CREATE TABLE dead_letter (
    id           uuid         PRIMARY KEY DEFAULT uuidv7(),
    -- The queue in which the message was waiting, for example integration.order-received.
    queue        varchar(100) NOT NULL,
    -- From RabbitMQ. rejected: the content is broken. delivery_limit: it failed too often.
    reason       text,
    -- Bytes and not text, because a broken message can have anything inside.
    content      bytea        NOT NULL,
    -- The content can be too long for an index, so the rule below uses its hash.
    content_hash bytea        NOT NULL GENERATED ALWAYS AS (sha256(content)) STORED,
    times        integer      NOT NULL DEFAULT 1,
    arrived_at   timestamptz  NOT NULL DEFAULT now(),
    -- Empty until an operator sends it again or closes it. Empty again when the same message comes back.
    closed_at    timestamptz,
    closed_by    uuid         REFERENCES app_user (id),
    sent_again   boolean      NOT NULL DEFAULT false,

    CONSTRAINT dead_letter_once UNIQUE (queue, content_hash)
);

-- Only the open messages are in this index, so it stays small when the table grows.
CREATE INDEX dead_letter_open ON dead_letter (arrived_at, id) WHERE closed_at IS NULL;
