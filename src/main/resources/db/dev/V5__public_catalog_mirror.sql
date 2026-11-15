-- CHỈ DEV/TEST. Dựng catalog mẫu theo đúng cấu trúc Supabase `public` (khóa bigint, bảng của pipeline),
-- để dev, test và production chạy cùng câu SQL. Production không chạy file này: catalog thật do pipeline ghi.
-- Khóa danh mục và nhà bán dùng đúng giá trị đang có trên Supabase (ví dụ laptops = 2, fptshop = 5).
-- Có chủ ý đưa vào các trường hợp khó của dữ liệu thật: thông số thô (url_path, small_image...),
-- mô tả HTML, giá 0 (price_status ZERO), stock_status REPORTED/UNKNOWN và một sản phẩm chưa có danh mục.

CREATE TABLE public.categories (
    category_key bigint NOT NULL PRIMARY KEY,
    parent_category_key bigint,
    category_code text,
    category_name text NOT NULL,
    category_status text NOT NULL,
    category_level integer,
    category_path text,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE public.retailers (
    retailer_key bigint NOT NULL PRIMARY KEY,
    marketplace text NOT NULL,
    retailer_name text NOT NULL,
    is_active boolean NOT NULL
);

CREATE TABLE public.products (
    product_key bigint NOT NULL PRIMARY KEY,
    product_name text NOT NULL,
    brand text,
    description text,
    image_url text,
    product_url text,
    category_key bigint,
    product_group_key bigint,
    is_active boolean NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE public.product_listings (
    listing_key bigint NOT NULL PRIMARY KEY,
    product_key bigint NOT NULL,
    retailer_key bigint NOT NULL,
    source_item_id text,
    sku text,
    product_url text NOT NULL,
    image_url text,
    first_seen_at timestamptz,
    last_seen_at timestamptz,
    is_active boolean NOT NULL
);

CREATE TABLE public.product_listing_snapshots (
    listing_observation_key bigint NOT NULL PRIMARY KEY,
    listing_key bigint NOT NULL,
    date_key integer NOT NULL,
    crawl_batch_key text NOT NULL,
    observed_at timestamptz NOT NULL,
    price numeric,
    original_price numeric,
    discount_percent numeric,
    currency character(3),
    condition text,
    stock_quantity integer,
    is_pre_order boolean,
    buying_options jsonb NOT NULL,
    price_status text,
    stock_status text,
    data_quality_key text,
    is_current boolean NOT NULL
);

CREATE TABLE public.product_specifications (
    product_spec_key bigint NOT NULL PRIMARY KEY,
    product_key bigint NOT NULL,
    attribute_key text,
    spec_name text NOT NULL,
    normalized_value text,
    raw_value text,
    spec_unit text,
    value_type text,
    source text,
    confidence_score numeric
);

INSERT INTO public.categories (category_key, parent_category_key, category_code, category_name, category_status, category_level, category_path) VALUES
    (1, NULL, 'computers', 'Computers', 'active', 0, 'computers'),
    (2, 1, 'laptops', 'Laptops', 'active', 1, 'computers/laptops'),
    (3, 1, 'desktop_pcs', 'Desktop Pcs', 'active', 1, 'computers/desktop_pcs'),
    (7, NULL, 'computer_components', 'Computer Components', 'active', 0, 'computer_components'),
    (8, 7, 'cpus', 'Cpus', 'active', 1, 'computer_components/cpus'),
    (9, 7, 'graphics_cards', 'Graphics Cards', 'active', 1, 'computer_components/graphics_cards'),
    (10, 7, 'ram_modules', 'Ram Modules', 'active', 1, 'computer_components/ram_modules'),
    (11, 7, 'solid_state_drives', 'Solid State Drives', 'active', 1, 'computer_components/solid_state_drives'),
    (17, NULL, 'displays', 'Displays', 'active', 0, 'displays'),
    (18, 17, 'monitors', 'Monitors', 'active', 1, 'displays/monitors'),
    (21, NULL, 'office_equipment', 'Office Equipment', 'active', 0, 'office_equipment'),
    (22, 21, 'printers', 'Printers', 'active', 1, 'office_equipment/printers'),
    (25, NULL, 'peripherals_accessories', 'Peripherals & Accessories', 'active', 0, 'peripherals_accessories'),
    (27, 25, 'mice', 'Mice', 'active', 1, 'peripherals_accessories/mice');

INSERT INTO public.retailers (retailer_key, marketplace, retailer_name, is_active) VALUES
    (1, 'VN', 'cellphones', true),
    (2, 'VN', 'hoanghamobile', true),
    (3, 'VN', 'phucanh', true),
    (4, 'VN', 'phongvu', true),
    (5, 'VN', 'fptshop', true),
    (6, 'VN', 'thuancomputer', true);

-- Mỗi cấu hình mẫu trở thành một sản phẩm, giống cách pipeline tách sản phẩm theo cấu hình.
CREATE TEMP TABLE variant_map ON COMMIT DROP AS
SELECT v.id AS variant_id,
       row_number() OVER (ORDER BY v.product_id, v.variant_key) AS product_key,
       count(*) OVER (PARTITION BY v.product_id) AS variants_of_product
FROM serving.product_variants v;

CREATE TEMP TABLE category_map (category_id varchar(40), category_key bigint) ON COMMIT DROP;
INSERT INTO category_map VALUES
    ('laptop', 2), ('pc', 3), ('cpu', 8), ('gpu', 9), ('ram', 10), ('ssd', 11), ('monitor', 18), ('printer', 22);

CREATE TEMP TABLE retailer_map (supplier_id varchar(40), retailer_key bigint) ON COMMIT DROP;
INSERT INTO retailer_map VALUES
    ('cellphones', 1), ('hoanghamobile', 2), ('phucanh', 3), ('phongvu', 4), ('fptshop', 5), ('nvt', 6);

INSERT INTO public.products (product_key, product_name, brand, description, category_key, is_active)
SELECT m.product_key,
       CASE WHEN m.variants_of_product > 1 THEN p.name || ' (' || v.name || ')' ELSE p.name END,
       p.brand,
       '<p>' || p.description || '</p><ul><li>' || (v.specs ->> 'summary') || '</li></ul>',
       c.category_key,
       p.active AND v.active
FROM variant_map m
JOIN serving.product_variants v ON v.id = m.variant_id
JOIN serving.products p ON p.id = v.product_id
JOIN category_map c ON c.category_id = p.category_id;

-- Một sản phẩm chưa có danh mục (84% sản phẩm thật đang như vậy).
INSERT INTO public.products (product_key, product_name, brand, description, category_key, is_active)
VALUES (100, 'Cáp sạc USB-C 1m', 'Ugreen', 'Cáp sạc nhanh 60W, dài 1m.', NULL, true);

CREATE TEMP TABLE offer_map ON COMMIT DROP AS
SELECT o.id AS offer_id, o.variant_id, m.product_key, r.retailer_key, o.price, o.original_price, o.availability,
       o.source_url, o.crawled_at, o.active,
       row_number() OVER (ORDER BY m.product_key, r.retailer_key) AS listing_key
FROM serving.offers o
JOIN variant_map m ON m.variant_id = o.variant_id
JOIN retailer_map r ON r.supplier_id = o.supplier_id;

INSERT INTO public.product_listings (listing_key, product_key, retailer_key, source_item_id, product_url,
                                     first_seen_at, last_seen_at, is_active)
SELECT listing_key, product_key, retailer_key, offer_id::text, source_url, crawled_at, crawled_at, active
FROM offer_map;

INSERT INTO public.product_listings (listing_key, product_key, retailer_key, source_item_id, product_url,
                                     image_url, first_seen_at, last_seen_at, is_active)
VALUES (1000, 100, 1, 'usb-c-1m', 'https://example.com/cellphones/cap-usb-c-1m', NULL, now(), now(), true);

-- Lịch sử giá: các mốc cũ (is_current=false) và một mốc hiện tại lấy từ offer.
-- Tồn kho theo cách pipeline ghi: REPORTED kèm số lượng, hoặc UNKNOWN.
INSERT INTO public.product_listing_snapshots (listing_observation_key, listing_key, date_key, crawl_batch_key,
        observed_at, price, original_price, currency, stock_quantity, is_pre_order, buying_options,
        price_status, stock_status, is_current)
SELECT row_number() OVER (ORDER BY om.listing_key, h.recorded_at), om.listing_key,
       to_char(h.recorded_at, 'YYYYMMDD')::integer, 'sample-history', h.recorded_at, h.price, NULL, 'VND',
       CASE h.availability WHEN 'IN_STOCK' THEN 15 WHEN 'LOW_STOCK' THEN 2 WHEN 'OUT_OF_STOCK' THEN 0 END,
       false, '["FIXED_PRICE"]'::jsonb,
       CASE WHEN h.price IS NULL THEN 'MISSING' ELSE 'OK' END,
       CASE WHEN h.availability IN ('IN_STOCK', 'LOW_STOCK', 'OUT_OF_STOCK') THEN 'REPORTED' ELSE 'UNKNOWN' END,
       false
FROM serving.price_history h
JOIN offer_map om ON om.offer_id = h.offer_id
WHERE h.recorded_at < om.crawled_at;

INSERT INTO public.product_listing_snapshots (listing_observation_key, listing_key, date_key, crawl_batch_key,
        observed_at, price, original_price, currency, stock_quantity, is_pre_order, buying_options,
        price_status, stock_status, is_current)
SELECT 10000 + om.listing_key, om.listing_key, to_char(om.crawled_at, 'YYYYMMDD')::integer, 'sample-current',
       om.crawled_at, om.price, om.original_price, 'VND',
       CASE om.availability WHEN 'IN_STOCK' THEN 15 WHEN 'LOW_STOCK' THEN 2 WHEN 'OUT_OF_STOCK' THEN 0 END,
       false, '["FIXED_PRICE"]'::jsonb,
       CASE WHEN om.price IS NULL THEN 'MISSING' ELSE 'OK' END,
       CASE WHEN om.availability IN ('IN_STOCK', 'LOW_STOCK', 'OUT_OF_STOCK') THEN 'REPORTED' ELSE 'UNKNOWN' END,
       true
FROM offer_map om;

INSERT INTO public.product_listing_snapshots (listing_observation_key, listing_key, date_key, crawl_batch_key,
        observed_at, price, currency, stock_quantity, is_pre_order, buying_options, price_status, stock_status,
        is_current)
VALUES (20000, 1000, to_char(now(), 'YYYYMMDD')::integer, 'sample-current', now(), 99000, 'VND', 40, false,
        '["FIXED_PRICE"]'::jsonb, 'OK', 'REPORTED', true);

-- Giá 0 (price_status ZERO) như dữ liệu thật: một mốc hiện tại chưa có giá được ghi thành 0.
UPDATE public.product_listing_snapshots
SET price = 0, price_status = 'ZERO'
WHERE listing_observation_key = (
    SELECT min(listing_observation_key) FROM public.product_listing_snapshots
    WHERE is_current AND price IS NULL);

-- Thông số: thông số thô dễ đọc (attribute_key NULL), thông số đã chuẩn hóa (có attribute_key)
-- và trường kỹ thuật của trang gốc mà web phải ẩn (url_path, small_image, meta_title).
CREATE TEMP TABLE spec_rows (product_key bigint, attribute_key text, spec_name text, normalized_value text,
                             raw_value text, spec_unit text) ON COMMIT DROP;

INSERT INTO spec_rows
SELECT m.product_key, NULL, 'Dung lượng RAM', v.specs ->> 'ram', v.specs ->> 'ram', NULL
FROM variant_map m JOIN serving.product_variants v ON v.id = m.variant_id WHERE v.specs ->> 'ram' IS NOT NULL
UNION ALL
SELECT m.product_key, NULL, 'Ổ cứng', v.specs ->> 'storage', v.specs ->> 'storage', NULL
FROM variant_map m JOIN serving.product_variants v ON v.id = m.variant_id WHERE v.specs ->> 'storage' IS NOT NULL
UNION ALL
SELECT m.product_key, NULL, 'Mô tả khác', v.specs ->> 'summary', v.specs ->> 'summary', NULL
FROM variant_map m JOIN serving.product_variants v ON v.id = m.variant_id WHERE v.specs ->> 'summary' IS NOT NULL
UNION ALL
SELECT pr.product_key, 'software.operating_system', 'Hệ điều hành', 'Windows 11 Pro', 'Windows 11 Pro', NULL
FROM public.products pr WHERE pr.category_key = 2
UNION ALL
SELECT pr.product_key, 'display.size_inches', 'Kích thước màn hình', '27', '27 inch', 'inch'
FROM public.products pr WHERE pr.category_key = 18
UNION ALL
SELECT pr.product_key, 'display.panel', 'Tấm nền', 'IPS', 'IPS', NULL
FROM public.products pr WHERE pr.category_key = 18
UNION ALL
SELECT pr.product_key, NULL, 'url_path', 'san-pham-' || pr.product_key || '.html', 'san-pham-' || pr.product_key || '.html', NULL
FROM public.products pr
UNION ALL
SELECT pr.product_key, NULL, 'small_image', 'https://example.com/media/' || pr.product_key || '.png',
       'https://example.com/media/' || pr.product_key || '.png', NULL
FROM public.products pr
UNION ALL
SELECT pr.product_key, NULL, 'meta_title', pr.product_name, pr.product_name, NULL
FROM public.products pr;

INSERT INTO public.product_specifications (product_spec_key, product_key, attribute_key, spec_name,
                                           normalized_value, raw_value, spec_unit, source)
SELECT row_number() OVER (ORDER BY product_key, attribute_key NULLS LAST, spec_name), product_key, attribute_key,
       spec_name, normalized_value, raw_value, spec_unit, 'sample'
FROM spec_rows;

-- Định nghĩa giống hệt public.product_catalog_current trên Supabase.
CREATE MATERIALIZED VIEW public.product_catalog_current AS
SELECT p.product_key, p.product_name, p.brand, p.description, p.image_url, p.product_url,
       c.category_key, c.category_name,
       min(s.price) AS min_price, max(s.price) AS max_price,
       count(DISTINCT l.retailer_key) AS retailer_count,
       max(s.observed_at) AS latest_observed_at
FROM public.products p
LEFT JOIN public.categories c ON c.category_key = p.category_key
LEFT JOIN public.product_listings l ON l.product_key = p.product_key AND l.is_active = true
LEFT JOIN public.product_listing_snapshots s ON s.listing_key = l.listing_key AND s.is_current = true
WHERE p.is_active = true
GROUP BY p.product_key, p.product_name, p.brand, p.description, p.image_url, p.product_url,
         c.category_key, c.category_name;

-- Cùng các index đang có trên Supabase, để kế hoạch truy vấn local giống production.
CREATE INDEX ON public.categories (category_code);
CREATE INDEX ON public.products (category_key);
CREATE INDEX ON public.products (brand);
CREATE INDEX ON public.product_listings (product_key);
CREATE INDEX ON public.product_listings (retailer_key);
CREATE INDEX ON public.product_listing_snapshots (listing_key, date_key);
CREATE INDEX ON public.product_listing_snapshots (listing_key) WHERE is_current = true;
CREATE INDEX ON public.product_specifications (product_key);
CREATE INDEX ON public.product_specifications (attribute_key);
CREATE INDEX ON public.product_catalog_current (product_key);
CREATE INDEX ON public.product_catalog_current (min_price);
CREATE INDEX ON public.product_catalog_current (category_name);
CREATE INDEX ON public.product_catalog_current USING gin (to_tsvector('simple', product_name));
