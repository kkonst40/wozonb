CREATE TABLE payment_conflicts (
    id UUID PRIMARY KEY,
    event_id UUID NOT NULL UNIQUE,
    order_id UUID NOT NULL REFERENCES orders (id),
    payment_id UUID NOT NULL,
    current_order_status VARCHAR(20) NOT NULL
        CHECK (current_order_status IN ('CONFIRMED', 'CANCELLED')),
    incoming_status VARCHAR(20) NOT NULL
        CHECK (incoming_status IN ('SUCCEEDED', 'DECLINED', 'FAILED')),
    event_type VARCHAR(40) NOT NULL,
    amount NUMERIC(19, 2) NOT NULL,
    currency CHAR(3) NOT NULL,
    reason VARCHAR(64) NOT NULL,
    payload JSONB NOT NULL,
    detected_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    resolved_at TIMESTAMPTZ,
    resolution VARCHAR(64),
    notes TEXT
);

CREATE INDEX idx_payment_conflicts_open
    ON payment_conflicts (detected_at)
    WHERE resolved_at IS NULL;

CREATE INDEX idx_payment_conflicts_order
    ON payment_conflicts (order_id, detected_at DESC);
