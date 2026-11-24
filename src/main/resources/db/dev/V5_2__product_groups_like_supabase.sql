-- CHỈ DEV/TEST. Mô phỏng cách pipeline ghi dữ liệu thật (Supabase 21/11/2026): mỗi trang nhà bán là một sản phẩm
-- riêng với đúng một listing; các sản phẩm cùng model được gom bằng product_group_key. Web so sánh giá theo nhóm này.
-- Ví dụ lấy từ dữ liệu thật: ASUS TUF Gaming A16 FA607NUQ-RL007W ở CellphoneS và Phúc Anh.
INSERT INTO public.products (product_key, product_name, brand, description, category_key, product_group_key, is_active)
VALUES
    (201, 'Laptop ASUS TUF Gaming A16 FA607NUQ-RL007W', 'ASUS', NULL, 2, 600, true),
    (202, 'Laptop Asus TUF Gaming A16 FA607NUQ-RL007W (R7 170/ 16GB/ 512GB SSD/ RTX 4050)', 'Asus', NULL, 2, 600, true);

INSERT INTO public.product_listings (listing_key, product_key, retailer_key, source_item_id, product_url,
                                     first_seen_at, last_seen_at, is_active)
VALUES
    (2001, 201, 1, 'asus-tuf-a16', 'https://example.com/cellphones/asus-tuf-a16', now(), now(), true),
    (2002, 202, 3, 'asus-tuf-a16', 'https://example.com/phucanh/asus-tuf-a16', now(), now(), true);

INSERT INTO public.product_listing_snapshots (listing_observation_key, listing_key, date_key, crawl_batch_key,
        observed_at, price, original_price, currency, stock_quantity, is_pre_order, buying_options, price_status,
        stock_status, is_current)
VALUES
    (30001, 2001, 20261101, 'sample-current', '2026-11-01 15:30:00+00', 35990000, 38490000, 'VND', 5, false,
     '["FIXED_PRICE"]'::jsonb, 'OK', 'REPORTED', true),
    (30002, 2002, 20261029, 'sample-history', '2026-10-29 13:30:00+00', 35990000, NULL, 'VND', 3, false,
     '["FIXED_PRICE"]'::jsonb, 'OK', 'REPORTED', false),
    (30003, 2002, 20261101, 'sample-current', '2026-11-01 13:30:00+00', 35290000, NULL, 'VND', 3, false,
     '["FIXED_PRICE"]'::jsonb, 'OK', 'REPORTED', true);
