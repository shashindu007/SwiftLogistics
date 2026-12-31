CREATE TABLE app_user (
    id            uuid         PRIMARY KEY DEFAULT uuidv7(),
    email         varchar(254) NOT NULL,
    name          varchar(100) NOT NULL,
    password_hash varchar(100) NOT NULL,
    role          varchar(10)  NOT NULL,
    created_at    timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT app_user_email_unique UNIQUE (email),
    -- "Shop@mail.lk" and "shop@mail.lk" are the same account.
    CONSTRAINT app_user_email_lower_case CHECK (email = lower(email)),
    CONSTRAINT app_user_role_known CHECK (role IN ('CLIENT', 'DRIVER', 'OPERATOR'))
);
