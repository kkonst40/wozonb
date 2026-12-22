ALTER TABLE notifications
    DROP CONSTRAINT notifications_type_check,
    ADD CONSTRAINT notifications_type_check
        CHECK (type IN (
            'ORDER_CREATED',
            'PAYMENT_SUCCEEDED',
            'PAYMENT_FAILED',
            'PAYMENT_TIMED_OUT'
        ));
