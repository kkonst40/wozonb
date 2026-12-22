CREATE TABLE inbox_events (
    event_id UUID PRIMARY KEY,
    event_type VARCHAR(150) NOT NULL,
    aggregate_type VARCHAR(100) NOT NULL,
    aggregate_id UUID NOT NULL,
    payload JSONB NOT NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

ALTER TABLE payments
    ADD COLUMN id UUID NOT NULL PRIMARY KEY,
    ADD COLUMN order_id UUID NOT NULL UNIQUE,
    ADD COLUMN source_event_id UUID NOT NULL UNIQUE
        REFERENCES inbox_events (event_id),
    ADD COLUMN customer_id UUID NOT NULL,
    ADD COLUMN amount NUMERIC(19, 2) NOT NULL CHECK (amount >= 0),
    ADD COLUMN currency CHAR(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'SUCCEEDED', 'FAILED')),
    ADD COLUMN created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;
