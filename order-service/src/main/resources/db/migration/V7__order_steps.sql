-- The newest state of each step, for the operator. The client never sees the errors.
CREATE TABLE order_step (
    order_id      uuid        NOT NULL REFERENCES client_order (id),
    -- The name of the system: CMS, WMS or ROS.
    step          varchar(10) NOT NULL,
    status        varchar(20) NOT NULL,
    -- integration-service does not report every attempt, so this means "at least".
    attempts      integer     NOT NULL,
    reference     varchar(50),
    last_error    varchar(500),
    -- The time of the first failed attempt. Empty again when the step works.
    problem_since timestamptz,
    -- The number of the event that wrote this row. An older event must not overwrite it.
    sequence      integer     NOT NULL,

    PRIMARY KEY (order_id, step)
);

-- Only the steps with a problem are in this index, so it stays small when the table grows.
CREATE INDEX order_step_problem ON order_step (problem_since, order_id) WHERE problem_since IS NOT NULL;

-- Who started which order again.
CREATE TABLE saga_restart (
    order_id     uuid        NOT NULL REFERENCES client_order (id),
    -- The event that the operator answers. So a double click restarts only once.
    sequence     integer     NOT NULL,
    operator_id  uuid        NOT NULL REFERENCES app_user (id),
    requested_at timestamptz NOT NULL DEFAULT now(),

    PRIMARY KEY (order_id, sequence)
);
