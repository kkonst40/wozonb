CREATE TABLE sellers (
    seller_id UUID PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    email VARCHAR(320) NOT NULL,
    password_hash VARCHAR(60) NOT NULL,
    auth_version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_sellers_email UNIQUE (email),
    CONSTRAINT sellers_name_not_blank CHECK (length(btrim(name)) > 0)
);

CREATE INDEX idx_sellers_created_at ON sellers (created_at DESC);

CREATE TABLE seller_refresh_sessions (
    token_id UUID PRIMARY KEY,
    session_id UUID NOT NULL,
    seller_id UUID NOT NULL REFERENCES sellers (seller_id) ON DELETE CASCADE,
    auth_version BIGINT NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ
);

CREATE INDEX idx_seller_refresh_sessions_seller_id ON seller_refresh_sessions (seller_id);
CREATE INDEX idx_seller_refresh_sessions_session_id ON seller_refresh_sessions (session_id);
CREATE INDEX idx_seller_refresh_sessions_expires_at ON seller_refresh_sessions (expires_at);
