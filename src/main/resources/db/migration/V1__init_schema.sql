-- PostgreSQL 14+. Canonical schema: docs/diagrams/schema-decimal.drawio.

-- Flyway owns DDL; sample catalog only in the dev/test migration location.

CREATE SCHEMA IF NOT EXISTS serving;

CREATE SCHEMA IF NOT EXISTS app;

CREATE TABLE serving.categories (
    id varchar(40) NOT NULL,
    name varchar(120) NOT NULL,
    description text,
    icon_url text,
    sort_order smallint NOT NULL DEFAULT 0,
    active boolean NOT NULL DEFAULT true,
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (id)
);

CREATE TABLE serving.products (
    id varchar(120) NOT NULL,
    category_id varchar(40) NOT NULL REFERENCES serving.categories (id),
    name varchar(250) NOT NULL,
    brand varchar(80),
    description text,
    image_url text,
    active boolean NOT NULL DEFAULT true,
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (id)
);

CREATE TABLE serving.product_variants (
    id uuid NOT NULL DEFAULT gen_random_uuid(),
    product_id varchar(120) NOT NULL REFERENCES serving.products (id),
    variant_key varchar(160) NOT NULL,
    name varchar(250) NOT NULL,
    specs jsonb NOT NULL DEFAULT '{}'::jsonb,
    image_url text,
    active boolean NOT NULL DEFAULT true,
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (id),
    UNIQUE (product_id, variant_key),
    CHECK (jsonb_typeof(specs) = 'object')
);

CREATE TABLE serving.suppliers (
    id varchar(40) NOT NULL,
    name varchar(160) NOT NULL,
    website text NOT NULL,
    logo_url text,
    location varchar(120),
    active boolean NOT NULL DEFAULT true,
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (id)
);

CREATE TABLE serving.offers (
    id uuid NOT NULL DEFAULT gen_random_uuid(),
    variant_id uuid NOT NULL REFERENCES serving.product_variants (id),
    supplier_id varchar(40) NOT NULL REFERENCES serving.suppliers (id),
    price numeric(19,2),
    original_price numeric(19,2),
    availability varchar(20) NOT NULL DEFAULT 'UNKNOWN',
    source_url text NOT NULL,
    crawled_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL DEFAULT now(),
    active boolean NOT NULL DEFAULT true,
    PRIMARY KEY (id),
    UNIQUE (variant_id, supplier_id),
    CHECK (price > 0),
    CHECK (original_price > 0),
    CHECK (original_price >= price),
    CHECK (availability IN ('IN_STOCK','LOW_STOCK','OUT_OF_STOCK','UNKNOWN')),
    CHECK (source_url ~ '^https://')
);

CREATE TABLE serving.price_history (
    offer_id uuid NOT NULL REFERENCES serving.offers (id),
    recorded_at timestamptz NOT NULL,
    price numeric(19,2),
    availability varchar(20) NOT NULL DEFAULT 'UNKNOWN',
    PRIMARY KEY (offer_id, recorded_at),
    CHECK (price > 0),
    CHECK (availability IN ('IN_STOCK','LOW_STOCK','OUT_OF_STOCK','UNKNOWN'))
);

CREATE TABLE app.users (
    id uuid NOT NULL DEFAULT gen_random_uuid(),
    email varchar(160) NOT NULL,
    full_name varchar(160),
    password_hash varchar(255) NOT NULL,
    role varchar(20) NOT NULL DEFAULT 'CUSTOMER',
    status varchar(12) NOT NULL DEFAULT 'ACTIVE',
    tracking_opt_out boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (id),
    CHECK (role IN ('CUSTOMER','ADMIN')),
    CHECK (status IN ('ACTIVE','LOCKED'))
);

CREATE TABLE app.carts (
    id uuid NOT NULL DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL UNIQUE REFERENCES app.users (id),
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (id)
);

CREATE TABLE app.cart_items (
    cart_id uuid NOT NULL REFERENCES app.carts (id),
    offer_id uuid NOT NULL REFERENCES serving.offers (id),
    quantity smallint NOT NULL,
    added_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (cart_id, offer_id),
    CHECK (quantity BETWEEN 1 AND 99)
);

CREATE TABLE app.events (
    id uuid NOT NULL DEFAULT gen_random_uuid(),
    user_id uuid REFERENCES app.users (id),
    session_key varchar(64) NOT NULL,
    event_type varchar(40) NOT NULL,
    product_id varchar(120) REFERENCES serving.products (id),
    offer_id uuid REFERENCES serving.offers (id),
    path text,
    payload jsonb NOT NULL DEFAULT '{}'::jsonb,
    occurred_at timestamptz NOT NULL,
    received_at timestamptz NOT NULL DEFAULT now(),
    synced_at timestamptz,
    PRIMARY KEY (id),
    CHECK (jsonb_typeof(payload) = 'object'),
    CHECK (event_type IN ('page_view','product_view','search','add_to_cart','recommendation_view','chatbot_open','outbound_click'))
);

CREATE TABLE app.recommendation_requests (
    id uuid NOT NULL DEFAULT gen_random_uuid(),
    user_id uuid REFERENCES app.users (id),
    category_id varchar(40) REFERENCES serving.categories (id),
    session_key varchar(64) NOT NULL,
    max_budget numeric(19,2),
    needs_text text,
    preferences jsonb NOT NULL DEFAULT '{}'::jsonb,
    personalized boolean NOT NULL DEFAULT false,
    model_version varchar(80),
    status varchar(12) NOT NULL,
    requested_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (id),
    CHECK (max_budget >= 0),
    CHECK (jsonb_typeof(preferences) = 'object'),
    CHECK (NOT personalized OR user_id IS NOT NULL),
    CHECK (status IN ('SUCCESS','FALLBACK','FAILED'))
);

CREATE TABLE app.recommendation_results (
    request_id uuid NOT NULL REFERENCES app.recommendation_requests (id),
    offer_id uuid NOT NULL REFERENCES serving.offers (id),
    position smallint NOT NULL,
    score numeric(5,2),
    reason text,
    price_snapshot numeric(19,2) NOT NULL,
    PRIMARY KEY (request_id, offer_id),
    UNIQUE (request_id, position),
    CHECK (position > 0),
    CHECK (score BETWEEN 0 AND 100),
    CHECK (price_snapshot > 0)
);

CREATE TABLE app.chat_conversations (
    id uuid NOT NULL DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES app.users (id),
    title varchar(200),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (id)
);

CREATE TABLE app.chat_messages (
    id uuid NOT NULL DEFAULT gen_random_uuid(),
    conversation_id uuid NOT NULL REFERENCES app.chat_conversations (id),
    sequence_no integer NOT NULL,
    sender varchar(12) NOT NULL,
    content text NOT NULL,
    model_version varchar(80),
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (id),
    UNIQUE (conversation_id, sequence_no),
    CHECK (sequence_no > 0),
    CHECK (sender IN ('USER','ASSISTANT'))
);

CREATE TABLE app.chat_message_products (
    message_id uuid NOT NULL REFERENCES app.chat_messages (id),
    product_id varchar(120) NOT NULL REFERENCES serving.products (id),
    position smallint NOT NULL,
    PRIMARY KEY (message_id, product_id),
    UNIQUE (message_id, position),
    CHECK (position > 0)
);

CREATE UNIQUE INDEX users_email_uq ON app.users (lower(email));

CREATE INDEX products_category_id_idx ON serving.products (category_id);

CREATE INDEX offers_supplier_id_idx ON serving.offers (supplier_id);

CREATE INDEX cart_items_offer_id_idx ON app.cart_items (offer_id);

CREATE INDEX events_user_id_idx ON app.events (user_id);

CREATE INDEX events_product_id_idx ON app.events (product_id);

CREATE INDEX events_offer_id_idx ON app.events (offer_id);

CREATE INDEX recommendation_requests_user_id_idx ON app.recommendation_requests (user_id);

CREATE INDEX recommendation_requests_category_id_idx ON app.recommendation_requests (category_id);

CREATE INDEX recommendation_results_offer_id_idx ON app.recommendation_results (offer_id);

CREATE INDEX chat_conversations_user_id_idx ON app.chat_conversations (user_id);

CREATE INDEX chat_message_products_product_id_idx ON app.chat_message_products (product_id);

CREATE INDEX variants_specs_idx ON serving.product_variants USING GIN (specs);

CREATE INDEX offers_variant_price_idx ON serving.offers (variant_id, price);

CREATE INDEX events_user_time_idx ON app.events (user_id, occurred_at DESC);

CREATE INDEX events_pending_idx ON app.events (received_at) WHERE synced_at IS NULL;

CREATE INDEX events_session_time_idx ON app.events (session_key, occurred_at DESC);

CREATE INDEX requests_user_time_idx ON app.recommendation_requests (user_id, requested_at DESC);
