-- Compatibility projection for the legacy Docker sample catalog.
ALTER TABLE serving.categories ADD COLUMN IF NOT EXISTS category_key varchar(40);
ALTER TABLE serving.categories ADD COLUMN IF NOT EXISTS category_code varchar(40);
ALTER TABLE serving.categories ADD COLUMN IF NOT EXISTS category_name varchar(120);
ALTER TABLE serving.categories ADD COLUMN IF NOT EXISTS category_status varchar(20);
UPDATE serving.categories SET category_key=id, category_code=id, category_name=name, category_status='ACTIVE';

ALTER TABLE serving.products ADD COLUMN IF NOT EXISTS product_key varchar(120);
ALTER TABLE serving.products ADD COLUMN IF NOT EXISTS product_name varchar(250);
ALTER TABLE serving.products ADD COLUMN IF NOT EXISTS category_key varchar(40);
ALTER TABLE serving.products ADD COLUMN IF NOT EXISTS is_active boolean;
UPDATE serving.products SET product_key=id, product_name=name, category_key=category_id, is_active=active;

CREATE OR REPLACE VIEW serving.retailers AS
SELECT id AS retailer_key, name AS retailer_name, active AS is_active FROM serving.suppliers;

CREATE OR REPLACE VIEW serving.product_listings AS
SELECT o.id::varchar AS listing_key, v.product_id AS product_key, o.supplier_id AS retailer_key,
       o.source_url AS product_url, NULL::text AS image_url, o.active AS is_active
FROM serving.offers o JOIN serving.product_variants v ON v.id=o.variant_id;

CREATE OR REPLACE VIEW serving.product_listing_snapshots AS
SELECT h.offer_id::varchar AS listing_key, h.recorded_at AS observed_at, h.price,
       NULL::numeric AS original_price, h.availability AS stock_status,
       h.recorded_at = max(h.recorded_at) OVER (PARTITION BY h.offer_id) AS is_current
FROM serving.price_history h;

CREATE OR REPLACE VIEW serving.product_specifications AS
SELECT v.product_id AS product_key, e.key AS spec_name, e.value AS normalized_value
FROM serving.product_variants v CROSS JOIN LATERAL jsonb_each_text(v.specs) e;
