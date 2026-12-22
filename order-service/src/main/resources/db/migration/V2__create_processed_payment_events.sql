CREATE TABLE processed_payment_events (
    event_id UUID PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES orders (id),
    processed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
