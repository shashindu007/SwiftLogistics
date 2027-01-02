-- How often somebody did something in one period of time, for example: 7 logins since 10:15.
-- UNLOGGED is faster, but the table is empty after a crash. For these counters, this is no problem.
CREATE UNLOGGED TABLE request_limit (
    -- Only a hash, so this table has no email addresses.
    key_hash     char(64)    NOT NULL,
    period_start timestamptz NOT NULL,
    requests     integer     NOT NULL DEFAULT 1,
    PRIMARY KEY (key_hash, period_start)
);
