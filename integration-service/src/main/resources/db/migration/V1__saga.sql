-- One saga for each order: the work of bringing the order to the CMS, the WMS and the ROS.
CREATE TABLE saga (
    -- The primary key makes sure that the same event creates only one saga.
    order_id        uuid             PRIMARY KEY,
    order_number    varchar(20)      NOT NULL,
    client_id       uuid             NOT NULL,
    product         varchar(200)     NOT NULL,
    quantity        integer          NOT NULL,
    weight_grams    integer          NOT NULL,
    recipient_name  varchar(100)     NOT NULL,
    address         varchar(300)     NOT NULL,
    latitude        double precision NOT NULL,
    longitude       double precision NOT NULL,
    status          varchar(20)      NOT NULL DEFAULT 'RUNNING',
    -- Nobody works on this saga before this time.
    next_attempt_at timestamptz      NOT NULL DEFAULT now(),
    created_at      timestamptz      NOT NULL DEFAULT now(),

    CONSTRAINT saga_order_number_unique UNIQUE (order_number),
    CONSTRAINT saga_status_known CHECK (status IN ('RUNNING', 'CONFIRMED'))
);

-- Only the unfinished sagas are in this index, so it stays small when the table grows.
CREATE INDEX saga_due ON saga (next_attempt_at) WHERE status = 'RUNNING';
