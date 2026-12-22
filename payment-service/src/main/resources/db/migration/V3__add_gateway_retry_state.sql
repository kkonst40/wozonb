ALTER TABLE payments
    ADD COLUMN idempotency_key VARCHAR(255),
    ADD COLUMN attempt_count INTEGER NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
    ADD COLUMN next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ADD COLUMN processing_started_at TIMESTAMPTZ,
    ADD COLUMN gateway_reference VARCHAR(255),
    ADD COLUMN last_error TEXT,
    ADD COLUMN completed_at TIMESTAMPTZ;

UPDATE payments
SET idempotency_key = 'payment:' || source_event_id::text;

ALTER TABLE payments
    ALTER COLUMN idempotency_key SET NOT NULL,
    ADD CONSTRAINT uq_payments_idempotency_key UNIQUE (idempotency_key),
    DROP CONSTRAINT payments_status_check,
    ADD CONSTRAINT ck_payments_status
        CHECK (status IN ('PENDING', 'PROCESSING', 'SUCCEEDED', 'DECLINED', 'FAILED'));

CREATE INDEX idx_payments_due
    ON payments (next_attempt_at, created_at)
    WHERE status IN ('PENDING', 'PROCESSING');
