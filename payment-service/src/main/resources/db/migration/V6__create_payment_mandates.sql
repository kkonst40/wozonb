CREATE TABLE payment_mandates (
    id UUID PRIMARY KEY,
    payment_method_id UUID NOT NULL REFERENCES payment_methods (id),
    provider_mandate_id VARCHAR(255),
    type VARCHAR(32) NOT NULL
        CHECK (type IN ('RECURRING', 'INSTALLMENT', 'UNSCHEDULED')),
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'ACTIVE', 'REVOKED', 'EXPIRED')),
    consent_at TIMESTAMPTZ NOT NULL,
    consent_ip VARCHAR(64),
    consent_user_agent TEXT,
    terms_version VARCHAR(64) NOT NULL,
    initial_network_transaction_id VARCHAR(255),
    authentication_status VARCHAR(32) NOT NULL DEFAULT 'AUTHENTICATED',
    max_amount_minor BIGINT,
    currency CHAR(3),
    frequency VARCHAR(32),
    next_charge_at TIMESTAMPTZ,
    expires_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_payment_mandates_payment_method UNIQUE (payment_method_id)
);
