CREATE TABLE inbox_events (
    event_id UUID PRIMARY KEY,
    event_type VARCHAR(150) NOT NULL,
    aggregate_type VARCHAR(100) NOT NULL,
    aggregate_id UUID NOT NULL,
    payload JSONB NOT NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE order_recipients (
    order_id UUID PRIMARY KEY,
    customer_id UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE notifications (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL,
    payment_id UUID,
    customer_id UUID,
    source_event_id UUID NOT NULL UNIQUE REFERENCES inbox_events (event_id),
    idempotency_key VARCHAR(255) NOT NULL UNIQUE,
    channel VARCHAR(20) NOT NULL CHECK (channel IN ('EMAIL')),
    type VARCHAR(40) NOT NULL
        CHECK (type IN ('ORDER_CREATED', 'PAYMENT_SUCCEEDED', 'PAYMENT_FAILED')),
    recipient VARCHAR(320) NOT NULL,
    subject VARCHAR(255) NOT NULL,
    body TEXT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'PROCESSING', 'SENT', 'FAILED')),
    attempt_count INTEGER NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    processing_started_at TIMESTAMPTZ,
    last_error TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    sent_at TIMESTAMPTZ
);

CREATE INDEX idx_notifications_due
    ON notifications (next_attempt_at, created_at)
    WHERE status IN ('PENDING', 'PROCESSING');

CREATE INDEX idx_notifications_order
    ON notifications (order_id, created_at DESC);

CREATE TABLE notification_outbox (
    event_id UUID PRIMARY KEY,
    notification_id UUID NOT NULL UNIQUE REFERENCES notifications (id),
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

CREATE INDEX idx_notification_outbox_pending
    ON notification_outbox (available_at, created_at)
    WHERE published_at IS NULL;
