ALTER TABLE payments
    ADD COLUMN charge_deadline_at TIMESTAMPTZ,
    ADD COLUMN reconciliation_attempts INTEGER NOT NULL DEFAULT 0
        CHECK (reconciliation_attempts >= 0);

UPDATE payments
SET charge_deadline_at = created_at + INTERVAL '15 minutes';

ALTER TABLE payments
    ALTER COLUMN charge_deadline_at SET DEFAULT CURRENT_TIMESTAMP + INTERVAL '15 minutes',
    ALTER COLUMN charge_deadline_at SET NOT NULL,
    DROP CONSTRAINT ck_payments_status,
    ALTER COLUMN status TYPE VARCHAR(32),
    ADD CONSTRAINT ck_payments_status CHECK (
        status IN (
            'PENDING',
            'PROCESSING',
            'RECONCILIATION_REQUIRED',
            'RECONCILING',
            'SUCCEEDED',
            'DECLINED',
            'FAILED'
        )
    );

CREATE INDEX idx_payments_reconciliation_due
    ON payments (next_attempt_at, created_at)
    WHERE status IN ('RECONCILIATION_REQUIRED', 'RECONCILING');
