INSERT INTO products (id, sku, seller_id, name, description, unit_price, currency, active, version, created_at, updated_at)
VALUES
    ('44444444-4444-4444-4444-444444444444', 'COFFEE', '77777777-7777-4777-8777-777777777777', 'Coffee', 'Roasted coffee beans', 21.25, 'USD', TRUE, 0, '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z'),
    ('55555555-5555-5555-5555-555555555555', 'TEA', '88888888-8888-4888-8888-888888888888', 'Tea', 'Black tea', 8.50, 'USD', TRUE, 0, '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z'),
    ('66666666-6666-6666-6666-666666666666', 'TRAVEL-MUG', '99999999-9999-4999-8999-999999999999', 'Travel mug', 'Insulated travel mug', 12.00, 'USD', TRUE, 0, '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z');

INSERT INTO product_stock (product_id, on_hand_quantity, reserved_quantity, low_stock_threshold, stock_version, updated_at)
SELECT id, 1000000, 0, NULL, 0, '2026-01-01T00:00:00Z'
FROM products;

INSERT INTO stock_movements (
    product_id, order_id, movement_type, on_hand_delta, reserved_delta,
    on_hand_after, reserved_after, stock_version_after, reason, created_at
)
SELECT id, NULL, 'INITIAL', 1000000, 0, 1000000, 0, 0, 'Test fixture', '2026-01-01T00:00:00Z'
FROM products;
