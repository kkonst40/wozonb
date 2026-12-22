ALTER TABLE products
ADD COLUMN seller_id UUID;
ALTER TABLE products
ALTER COLUMN seller_id
SET NOT NULL;
CREATE INDEX products_seller_idx ON products (seller_id);