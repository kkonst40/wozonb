ALTER TABLE orders
    ADD COLUMN payment_method_id UUID;

CREATE INDEX idx_orders_payment_method
    ON orders (payment_method_id);
