-- One request of an operator: plan the routes of one day. The ROS answers later.
CREATE TABLE route_plan (
    id           uuid        PRIMARY KEY,
    day          date        NOT NULL,
    status       varchar(10) NOT NULL DEFAULT 'REQUESTED',
    -- Only for FAILED: why the ROS refuses the plan.
    problem      varchar(500),
    -- Number of orders that fit in no vehicle.
    not_planned  integer     NOT NULL DEFAULT 0,
    requested_by uuid        NOT NULL REFERENCES app_user (id),
    requested_at timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT route_plan_status_known CHECK (status IN ('REQUESTED', 'PLANNED', 'FAILED'))
);

-- One driver on one day. For the ROS, the id of the route is the id of the vehicle.
CREATE TABLE route (
    id               uuid   PRIMARY KEY,
    plan_id          uuid   NOT NULL REFERENCES route_plan (id),
    day              date   NOT NULL,
    driver_id        uuid   NOT NULL REFERENCES app_user (id),
    max_weight_grams bigint NOT NULL,
    distance_meters  bigint NOT NULL DEFAULT 0,

    CONSTRAINT route_driver_day_unique UNIQUE (day, driver_id)
);

-- Filled only when one existing route is planned again, for an urgent order.
ALTER TABLE route_plan ADD COLUMN route_id uuid REFERENCES route (id);
-- A route cannot be planned again twice at the same time.
CREATE UNIQUE INDEX route_plan_one_open ON route_plan (route_id) WHERE status = 'REQUESTED';

CREATE TABLE route_stop (
    -- The primary key makes sure that an order is on one route only.
    order_id    uuid        PRIMARY KEY REFERENCES client_order (id),
    route_id    uuid        NOT NULL REFERENCES route (id),
    position    integer     NOT NULL,
    -- Empty until the driver was there.
    result      varchar(10),
    reason      varchar(30),
    note        varchar(500),
    finished_at timestamptz,

    -- Checked at the end of the transaction, because a new plan changes many positions at once.
    CONSTRAINT route_stop_position_unique UNIQUE (route_id, position) DEFERRABLE INITIALLY DEFERRED
);

ALTER TABLE client_order
    -- The plan that has this order, so two plans never take the same one. Empty: the order waits for a plan.
    ADD COLUMN route_plan_id uuid REFERENCES route_plan (id),
    -- Why this order cannot be planned. Empty: no problem.
    ADD COLUMN route_problem varchar(200);

CREATE INDEX client_order_route_plan ON client_order (route_plan_id) WHERE route_plan_id IS NOT NULL;
-- For the next plan. Only the packed orders without a plan are in this index, so it stays small.
CREATE INDEX client_order_waiting_for_route ON client_order (created_at, id)
    WHERE status = 'READY' AND route_plan_id IS NULL;

-- A route plan belongs to many orders, so its event has no order id.
ALTER TABLE outbox ALTER COLUMN order_id DROP NOT NULL;
