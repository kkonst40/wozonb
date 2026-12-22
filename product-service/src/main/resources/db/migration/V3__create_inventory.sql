CREATE TABLE product_stock (
    product_id UUID PRIMARY KEY REFERENCES products (id),
    on_hand_quantity INTEGER NOT NULL,
    reserved_quantity INTEGER NOT NULL DEFAULT 0,
    low_stock_threshold INTEGER,
    stock_version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT product_stock_on_hand_non_negative CHECK (on_hand_quantity >= 0),
    CONSTRAINT product_stock_reserved_non_negative CHECK (reserved_quantity >= 0),
    CONSTRAINT product_stock_available_non_negative CHECK (on_hand_quantity >= reserved_quantity),
    CONSTRAINT product_stock_threshold_non_negative
        CHECK (low_stock_threshold IS NULL OR low_stock_threshold >= 0)
);

CREATE TABLE stock_reservations (
    order_id UUID PRIMARY KEY,
    status VARCHAR(20) NOT NULL
        CHECK (status IN ('ACTIVE', 'CONFIRMED', 'RELEASED', 'EXPIRED')),
    expires_at TIMESTAMPTZ NOT NULL,
    confirmed_late BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX stock_reservations_active_expiry_idx
    ON stock_reservations (expires_at)
    WHERE status = 'ACTIVE';

CREATE TABLE stock_reservation_items (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES stock_reservations (order_id) ON DELETE CASCADE,
    product_id UUID NOT NULL REFERENCES products (id),
    quantity INTEGER NOT NULL,
    CONSTRAINT stock_reservation_items_quantity_positive CHECK (quantity > 0),
    CONSTRAINT stock_reservation_items_order_product_unique UNIQUE (order_id, product_id)
);

CREATE INDEX stock_reservation_items_product_idx
    ON stock_reservation_items (product_id);

CREATE TABLE stock_movements (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    product_id UUID NOT NULL REFERENCES products (id),
    order_id UUID,
    movement_type VARCHAR(30) NOT NULL
        CHECK (movement_type IN (
            'INITIAL', 'RESERVED', 'CONFIRMED', 'RELEASED', 'EXPIRED',
            'LATE_CONFIRMED', 'SET', 'ADJUSTMENT'
        )),
    on_hand_delta INTEGER NOT NULL,
    reserved_delta INTEGER NOT NULL,
    on_hand_after INTEGER NOT NULL,
    reserved_after INTEGER NOT NULL,
    stock_version_after BIGINT NOT NULL,
    reason VARCHAR(500),
    adjustment_key VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX stock_movements_product_created_idx
    ON stock_movements (product_id, created_at DESC);

CREATE INDEX stock_movements_order_idx ON stock_movements (order_id);

CREATE TABLE stock_adjustments (
    idempotency_key VARCHAR(255) PRIMARY KEY,
    product_id UUID NOT NULL REFERENCES products (id),
    request_hash VARCHAR(64) NOT NULL,
    delta INTEGER NOT NULL,
    adjustment_type VARCHAR(20) NOT NULL
        CHECK (adjustment_type IN ('RESTOCK', 'CORRECTION', 'RETURN', 'DAMAGE')),
    reason VARCHAR(500) NOT NULL,
    result_on_hand INTEGER,
    result_reserved INTEGER,
    result_low_stock_threshold INTEGER,
    result_stock_version BIGINT,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX stock_adjustments_product_idx
    ON stock_adjustments (product_id, created_at DESC);

CREATE TABLE processed_payment_events (
    event_id UUID PRIMARY KEY,
    order_id UUID NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX processed_payment_events_order_idx
    ON processed_payment_events (order_id);

CREATE TABLE inventory_conflicts (
    id UUID PRIMARY KEY,
    event_id UUID NOT NULL UNIQUE,
    order_id UUID NOT NULL,
    payment_id UUID,
    incoming_status VARCHAR(20),
    event_type VARCHAR(40),
    reason VARCHAR(64) NOT NULL,
    payload JSONB NOT NULL,
    detected_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    resolved_at TIMESTAMPTZ,
    resolution VARCHAR(64),
    notes TEXT
);

CREATE INDEX inventory_conflicts_open_idx
    ON inventory_conflicts (detected_at)
    WHERE resolved_at IS NULL;

CREATE INDEX inventory_conflicts_order_idx
    ON inventory_conflicts (order_id, detected_at DESC);

INSERT INTO product_stock (
    product_id, on_hand_quantity, reserved_quantity, low_stock_threshold, stock_version, updated_at
)
SELECT id, 1000000, 0, NULL, 0, now()
FROM products;

INSERT INTO stock_movements (
    product_id, order_id, movement_type, on_hand_delta, reserved_delta,
    on_hand_after, reserved_after, stock_version_after, reason, created_at
)
SELECT id, NULL, 'INITIAL', 1000000, 0, 1000000, 0, 0, 'Migration backfill', now()
FROM products;
