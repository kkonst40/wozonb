CREATE TABLE payment_result_outbox (
    event_id UUID PRIMARY KEY,
    payment_id UUID NOT NULL UNIQUE REFERENCES payments (id),
    event_type VARCHAR(100) NOT NULL,
    payload JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    available_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    claimed_at TIMESTAMPTZ,
    claim_token UUID,
    published_at TIMESTAMPTZ,
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    last_error TEXT
);

CREATE INDEX idx_payment_result_outbox_pending
    ON payment_result_outbox (available_at, created_at)
    WHERE published_at IS NULL;
