-- Serving store read-model of Gold (docs/DATA_CONTRACT.md §4b).
-- PostgreSQL is a read-model: Gold stays the single source of truth; nothing
-- writes back. One load = full rebuild of the three catalog tables + one
-- sync_run audit row (reconcile by row counts + parse report, like Gold's
-- COMMITTED_AND_RECONCILED).

CREATE TABLE IF NOT EXISTS catalog_product (
    product_key        text PRIMARY KEY,
    listing_key        text NOT NULL,
    source             text NOT NULL,
    category_code      text NOT NULL,
    brand              text,
    name               text NOT NULL,
    description        text,
    image_url          text,
    product_url        text,
    is_active          boolean NOT NULL,
    gold_snapshot_id   text,
    source_snapshot_id bigint,
    observed_at        timestamptz,
    registry_version   text
);
CREATE INDEX IF NOT EXISTS idx_catalog_product_cat
    ON catalog_product (category_code, is_active);

CREATE TABLE IF NOT EXISTS catalog_offer (
    offer_id       text PRIMARY KEY,
    product_key    text NOT NULL REFERENCES catalog_product (product_key) ON DELETE CASCADE,
    listing_key    text NOT NULL,
    retailer       text,
    currency       text NOT NULL DEFAULT 'VND',
    price_vnd      bigint,
    price_status   text,
    stock_quantity integer,
    stock_status   text,
    condition      text,
    availability_status text NOT NULL DEFAULT 'OUT_OF_STOCK',
    eligible       boolean NOT NULL,
    observed_at    timestamptz
);
ALTER TABLE catalog_offer
    ADD COLUMN IF NOT EXISTS availability_status text NOT NULL DEFAULT 'OUT_OF_STOCK';
CREATE INDEX IF NOT EXISTS idx_catalog_offer_product
    ON catalog_offer (product_key, eligible);

CREATE TABLE IF NOT EXISTS catalog_attribute (
    product_key      text NOT NULL REFERENCES catalog_product (product_key) ON DELETE CASCADE,
    source           text NOT NULL,
    attribute        text NOT NULL,
    value_num        double precision,
    value_str        text,
    value_status     text NOT NULL
                     CHECK (value_status IN ('ok', 'ambiguous', 'missing', 'unparseable')),
    raw_value        text,
    spec_names       text[],
    registry_version text,
    PRIMARY KEY (product_key, source, attribute)
);
CREATE INDEX IF NOT EXISTS idx_catalog_attribute_attr
    ON catalog_attribute (attribute, value_num);
CREATE INDEX IF NOT EXISTS idx_catalog_attribute_status
    ON catalog_attribute (value_status);

CREATE TABLE IF NOT EXISTS sync_run (
    run_id             bigserial PRIMARY KEY,
    source_path        text,
    gold_snapshot_id   text,
    source_snapshot_id bigint,
    registry_version   text,
    row_counts         jsonb NOT NULL,
    parse_report       jsonb NOT NULL,
    started_at         timestamptz NOT NULL DEFAULT now(),
    finished_at        timestamptz
);
