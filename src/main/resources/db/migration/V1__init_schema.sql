-- V1: lược đồ khởi tạo cho Smart Store Web (PostgreSQL).
-- Trạng thái: thiết kế dự kiến. Chưa có Flyway trong pom.xml nên file này CHƯA được chạy tự động;
-- xem docs/database.md trước khi thêm dependency và bật migration.

CREATE TABLE categories (
    id          VARCHAR(40)  PRIMARY KEY,           -- slug: 'laptop', 'ssd'
    name        VARCHAR(120) NOT NULL,
    description TEXT,
    icon        VARCHAR(40)  NOT NULL,              -- id symbol trong static/images/icons.svg
    sort_order  SMALLINT     NOT NULL DEFAULT 0
);

CREATE TABLE suppliers (
    id          VARCHAR(40)  PRIMARY KEY,           -- slug: 'tech', 'office', 'computer'
    name        VARCHAR(160) NOT NULL,
    description TEXT,
    location    VARCHAR(120),
    rating      NUMERIC(2,1) CHECK (rating BETWEEN 0 AND 5),
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE products (
    id          VARCHAR(80)  PRIMARY KEY,           -- slug: 'dell-latitude-7420'
    name        VARCHAR(200) NOT NULL,
    brand       VARCHAR(80)  NOT NULL,
    category_id VARCHAR(40)  NOT NULL REFERENCES categories (id),
    description TEXT,
    rating      NUMERIC(2,1) CHECK (rating BETWEEN 0 AND 5),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_products_category ON products (category_id);

-- Thông số kỹ thuật dạng danh sách có thứ tự (DemoCatalog.Product.specs).
CREATE TABLE product_specs (
    product_id  VARCHAR(80)  NOT NULL REFERENCES products (id) ON DELETE CASCADE,
    position    SMALLINT     NOT NULL,
    label       VARCHAR(200) NOT NULL,
    PRIMARY KEY (product_id, position)
);

-- Một sản phẩm có nhiều chào bán; mỗi nhà cung cấp chào bán tối đa một lần cho một sản phẩm.
CREATE TABLE offers (
    id          VARCHAR(120) PRIMARY KEY,           -- '<product_id>-<supplier_id>'
    product_id  VARCHAR(80)  NOT NULL REFERENCES products (id) ON DELETE CASCADE,
    supplier_id VARCHAR(40)  NOT NULL REFERENCES suppliers (id),
    price       BIGINT       NOT NULL CHECK (price >= 0),   -- VND, không phần thập phân
    stock       INTEGER      NOT NULL CHECK (stock >= 0),
    ai_score    SMALLINT     CHECK (ai_score BETWEEN 0 AND 100),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UNIQUE (product_id, supplier_id)
);
CREATE INDEX idx_offers_product_price ON offers (product_id, price);
CREATE INDEX idx_offers_supplier      ON offers (supplier_id);

CREATE TABLE users (
    id            UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    email         VARCHAR(160) NOT NULL UNIQUE,
    full_name     VARCHAR(160),
    password_hash VARCHAR(100) NOT NULL,            -- BCrypt
    role          VARCHAR(20)  NOT NULL DEFAULT 'CUSTOMER' CHECK (role IN ('CUSTOMER', 'ADMIN')),
    tracking_opt_out BOOLEAN   NOT NULL DEFAULT FALSE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- Giỏ nhu cầu: khách chưa đăng nhập dùng anon_key (khóa sinh ở trình duyệt).
CREATE TABLE carts (
    id         UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID        REFERENCES users (id) ON DELETE CASCADE,
    anon_key   VARCHAR(64),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (user_id IS NOT NULL OR anon_key IS NOT NULL)
);
CREATE UNIQUE INDEX idx_carts_user ON carts (user_id) WHERE user_id IS NOT NULL;
CREATE UNIQUE INDEX idx_carts_anon ON carts (anon_key) WHERE anon_key IS NOT NULL;

-- Giỏ lưu theo chào bán, không theo sản phẩm: cùng sản phẩm từ hai nhà cung cấp là hai dòng.
CREATE TABLE cart_items (
    cart_id  UUID        NOT NULL REFERENCES carts (id) ON DELETE CASCADE,
    offer_id VARCHAR(120) NOT NULL REFERENCES offers (id) ON DELETE CASCADE,
    quantity SMALLINT    NOT NULL CHECK (quantity BETWEEN 1 AND 99),
    added_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (cart_id, offer_id)
);

-- Hành vi người dùng gửi về DE. Xem docs/tracking-events.md cho payload từng loại.
CREATE TABLE events (
    id          BIGSERIAL   PRIMARY KEY,
    event_type  VARCHAR(40) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    session_key VARCHAR(64) NOT NULL,
    user_id     UUID        REFERENCES users (id) ON DELETE SET NULL,
    path        VARCHAR(200),
    payload     JSONB       NOT NULL DEFAULT '{}'::jsonb
);
CREATE INDEX idx_events_type_time ON events (event_type, occurred_at DESC);
CREATE INDEX idx_events_session   ON events (session_key, occurred_at DESC);

-- Lưu lại yêu cầu đề xuất và kết quả đã trả để đối chiếu với mô hình của DE.
CREATE TABLE recommendation_requests (
    id           BIGSERIAL   PRIMARY KEY,
    requested_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    session_key  VARCHAR(64) NOT NULL,
    user_id      UUID        REFERENCES users (id) ON DELETE SET NULL,
    category_id  VARCHAR(40) REFERENCES categories (id),
    max_budget   BIGINT      CHECK (max_budget >= 0),
    model_version VARCHAR(40)
);

CREATE TABLE recommendation_results (
    request_id BIGINT       NOT NULL REFERENCES recommendation_requests (id) ON DELETE CASCADE,
    position   SMALLINT     NOT NULL,
    offer_id   VARCHAR(120) NOT NULL REFERENCES offers (id),
    score      SMALLINT     CHECK (score BETWEEN 0 AND 100),
    PRIMARY KEY (request_id, position)
);
