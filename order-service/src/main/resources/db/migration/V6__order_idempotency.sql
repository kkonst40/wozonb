ALTER TABLE orders
    ADD COLUMN request_hash VARCHAR(64),
    ADD COLUMN request_hash_version SMALLINT NOT NULL DEFAULT 1;

DROP INDEX IF EXISTS uq_orders_idempotency_key;

CREATE UNIQUE INDEX uq_orders_customer_idempotency
    ON orders (customer_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
