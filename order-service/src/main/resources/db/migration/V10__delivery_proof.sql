-- The photo or the signature that a driver has made at a stop. The newest one replaces the one before.
CREATE TABLE delivery_proof (
    order_id     uuid        PRIMARY KEY REFERENCES client_order (id),
    driver_id    uuid        NOT NULL REFERENCES app_user (id),
    -- What we have found in the content, and not what the phone has told us.
    content_type varchar(10) NOT NULL,
    content      bytea       NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT delivery_proof_type_known CHECK (content_type IN ('image/jpeg', 'image/png')),
    CONSTRAINT delivery_proof_size CHECK (octet_length(content) <= 512000)
);
