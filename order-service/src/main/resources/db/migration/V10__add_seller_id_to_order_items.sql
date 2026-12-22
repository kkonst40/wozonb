ALTER TABLE order_items
    ADD COLUMN seller_id UUID;

CREATE INDEX idx_order_items_seller_order
    ON order_items (seller_id, order_id);
