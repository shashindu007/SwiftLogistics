-- The number of the last WMS event that we handled. After a new connection we ask for all events after it.
CREATE TABLE wms_cursor (
    -- The table always has exactly one row.
    id       integer PRIMARY KEY DEFAULT 1 CHECK (id = 1),
    last_seq bigint  NOT NULL
);

INSERT INTO wms_cursor (last_seq) VALUES (0);
