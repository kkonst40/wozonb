CREATE TABLE customers (
    customer_id UUID PRIMARY KEY,
    email VARCHAR(320) NOT NULL,
    name VARCHAR(200),
    password_hash VARCHAR(60) NOT NULL,
    auth_version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_customers_email UNIQUE (email)
);

CREATE INDEX idx_customers_created_at ON customers (created_at DESC);

CREATE TABLE customer_refresh_sessions (
    token_id UUID PRIMARY KEY,
    session_id UUID NOT NULL,
    customer_id UUID NOT NULL REFERENCES customers(customer_id) ON DELETE CASCADE,
    auth_version BIGINT NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ
);

CREATE INDEX idx_customer_refresh_sessions_customer_id
    ON customer_refresh_sessions (customer_id);

CREATE INDEX idx_customer_refresh_sessions_session_id
    ON customer_refresh_sessions (session_id);

CREATE INDEX idx_customer_refresh_sessions_expires_at
    ON customer_refresh_sessions (expires_at);
