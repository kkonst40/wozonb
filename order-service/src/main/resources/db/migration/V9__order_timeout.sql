ALTER TABLE orders
    ADD COLUMN cancellation_reason VARCHAR(32)
        CHECK (cancellation_reason IS NULL
               OR cancellation_reason IN ('PAYMENT_TIMEOUT'));

CREATE INDEX idx_orders_pending_created_at
    ON orders (created_at)
    WHERE status = 'PENDING';
