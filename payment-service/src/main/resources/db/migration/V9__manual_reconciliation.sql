ALTER TABLE payments
    DROP CONSTRAINT ck_payments_status,
    ADD CONSTRAINT ck_payments_status CHECK (
        status IN (
            'PENDING',
            'PROCESSING',
            'RECONCILIATION_REQUIRED',
            'RECONCILING',
            'MANUAL_RECONCILIATION_REQUIRED',
            'SUCCEEDED',
            'DECLINED',
            'FAILED'
        )
    ),
    ADD COLUMN manual_reconciliation_since TIMESTAMPTZ,
    ADD COLUMN manual_retry_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN last_manual_retry_at TIMESTAMPTZ,
    ADD COLUMN last_manual_retry_by VARCHAR(255),
    ADD COLUMN manual_resolution_note TEXT;

CREATE INDEX idx_payments_manual_reconciliation
    ON payments (manual_reconciliation_since)
    WHERE status = 'MANUAL_RECONCILIATION_REQUIRED';
