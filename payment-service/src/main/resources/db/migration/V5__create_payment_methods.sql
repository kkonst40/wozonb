CREATE TABLE payment_methods (
    id UUID PRIMARY KEY,
    customer_id UUID NOT NULL,
    provider VARCHAR(32) NOT NULL,
    provider_customer_id VARCHAR(255) NOT NULL,
    provider_payment_method_id VARCHAR(255) NOT NULL,
    token_type VARCHAR(32) NOT NULL DEFAULT 'PSP_TOKEN',
    brand VARCHAR(32) NOT NULL,
    last4 CHAR(4) NOT NULL,
    exp_month SMALLINT NOT NULL CHECK (exp_month BETWEEN 1 AND 12),
    exp_year SMALLINT NOT NULL CHECK (exp_year >= 2000),
    cardholder_name VARCHAR(255),
    billing_country CHAR(2),
    fingerprint VARCHAR(255),
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'ACTIVE', 'FAILED', 'EXPIRED', 'REVOKED')),
    provider_challenge_id VARCHAR(255),
    is_default BOOLEAN NOT NULL DEFAULT FALSE,
    idempotency_key VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_used_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ,
    CONSTRAINT uq_payment_methods_idempotency_key UNIQUE (idempotency_key),
    CONSTRAINT uq_payment_methods_provider_token
        UNIQUE (provider, provider_payment_method_id)
);

CREATE INDEX idx_payment_methods_customer
    ON payment_methods (customer_id, status);

CREATE UNIQUE INDEX uq_payment_methods_default
    ON payment_methods (customer_id)
    WHERE is_default AND status = 'ACTIVE';
