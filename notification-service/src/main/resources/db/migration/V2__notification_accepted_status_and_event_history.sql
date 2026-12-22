ALTER TABLE notifications
    ADD COLUMN accepted_at TIMESTAMPTZ,
    DROP CONSTRAINT notifications_status_check,
    ADD CONSTRAINT notifications_status_check
        CHECK (status IN ('PENDING', 'PROCESSING', 'ACCEPTED', 'SENT', 'FAILED'));

ALTER TABLE notification_outbox
    DROP CONSTRAINT notification_outbox_notification_id_key,
    ADD CONSTRAINT uq_notification_outbox_notification_event
        UNIQUE (notification_id, event_type);
