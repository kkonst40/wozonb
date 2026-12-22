ALTER TABLE payments
    ADD COLUMN payment_method_id UUID REFERENCES payment_methods (id),
    ADD COLUMN payment_method_token VARCHAR(255),
    ADD COLUMN mandate_id UUID REFERENCES payment_mandates (id),
    ADD COLUMN initiator VARCHAR(16) NOT NULL DEFAULT 'CARDHOLDER'
        CHECK (initiator IN ('CARDHOLDER', 'MERCHANT')),
    ADD COLUMN stored_credential_reason VARCHAR(32)
        CHECK (stored_credential_reason IN ('RECURRING', 'INSTALLMENT', 'UNSCHEDULED')),
    ADD COLUMN stored_credential_usage VARCHAR(16)
        CHECK (stored_credential_usage IN ('FIRST', 'SUBSEQUENT')),
    ADD COLUMN network_transaction_id VARCHAR(255),
    ADD COLUMN gateway_payment_id VARCHAR(255),
    ADD COLUMN authorization_code VARCHAR(32),
    ADD COLUMN decline_code VARCHAR(64),
    ADD COLUMN three_ds_status VARCHAR(32),
    ADD COLUMN card_brand VARCHAR(32),
    ADD COLUMN card_last4 CHAR(4);

CREATE INDEX idx_payments_payment_method
    ON payments (payment_method_id);
