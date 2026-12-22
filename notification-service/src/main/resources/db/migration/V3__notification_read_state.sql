ALTER TABLE notifications
    ADD COLUMN read_at TIMESTAMPTZ;

CREATE INDEX idx_notifications_customer_created
    ON notifications (customer_id, created_at DESC)
    WHERE customer_id IS NOT NULL;

CREATE INDEX idx_notifications_customer_unread
    ON notifications (customer_id)
    WHERE customer_id IS NOT NULL AND read_at IS NULL;
