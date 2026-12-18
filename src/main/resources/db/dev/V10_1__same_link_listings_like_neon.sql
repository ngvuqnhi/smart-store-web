-- CHỈ DEV/TEST. Mô phỏng dữ liệu thật trên Neon (nạp 15–17/12/2026): pipeline nạp lại cùng một link nhà bán thì tạo
-- sản phẩm và tin đăng mới, sản phẩm/tin cũ vẫn còn. Ví dụ thật: HP 14-hc0028TU ở FPT Shop có tin 53028 (sản phẩm
-- 65641) và 59330 (sản phẩm 71943) cùng link; sản phẩm cũ còn lại không tin đăng nào (6.420 dòng như vậy).
-- Web chỉ lấy tin mới nhất làm giá hiện tại, tin cũ vào lịch sử giá; sản phẩm không còn nơi bán thì ẩn khỏi danh sách,
-- mở mã cũ thì chuyển sang sản phẩm mới.
INSERT INTO public.products (product_key, product_name, brand, description, category_key, product_group_key, is_active,
                             product_url)
VALUES
    (221, 'Laptop HP 14-hc0028TU Ultra 5 225U (D72BJPA)', 'HP', NULL, 2, 630, true,
     'https://example.com/fptshop/hp-14-hc0028tu'),
    (222, 'Laptop HP 14-hc0028TU Ultra 5 225U (D72BJPA)', 'HP', NULL, 2, 631, true,
     'https://example.com/fptshop/hp-14-hc0028tu'),
    (223, 'Laptop HP 14-hc0028TU Ultra 5 225U (D72BJPA)', 'HP', NULL, 2, NULL, true,
     'https://example.com/fptshop/hp-14-hc0028tu');

-- Tin mới ghi link có "/" cuối: vẫn là cùng một trang.
INSERT INTO public.product_listings (listing_key, product_key, retailer_key, source_item_id, product_url,
                                     first_seen_at, last_seen_at, is_active)
VALUES
    (2021, 221, 5, 'hp-14-hc0028tu-a', 'https://example.com/fptshop/hp-14-hc0028tu',
     '2026-10-29 05:00:00+00', '2026-10-29 05:00:00+00', true),
    (2022, 222, 5, 'hp-14-hc0028tu-b', 'https://example.com/fptshop/hp-14-hc0028tu/',
     '2026-11-01 05:00:00+00', '2026-11-01 05:00:00+00', true);

-- Tin cũ rẻ hơn: web vẫn phải lấy giá của tin mới.
INSERT INTO public.product_listing_snapshots (listing_observation_key, listing_key, date_key, crawl_batch_key,
        observed_at, price, original_price, currency, stock_quantity, is_pre_order, buying_options, price_status,
        stock_status, is_current)
VALUES
    (30021, 2021, 20261029, 'sample-history', '2026-10-29 05:00:00+00', 15490000, NULL, 'VND', 3, false,
     '["FIXED_PRICE"]'::jsonb, 'OK', 'REPORTED', true),
    (30022, 2022, 20261101, 'sample-current', '2026-11-01 05:00:00+00', 15990000, NULL, 'VND', 2, false,
     '["FIXED_PRICE"]'::jsonb, 'OK', 'REPORTED', true);

UPDATE public.products SET gold_key = encode(sha256(convert_to('product:' || product_key, 'UTF8')), 'hex')
WHERE product_key IN (221, 222, 223);
UPDATE public.product_listings SET gold_key = encode(sha256(convert_to('listing:' || listing_key, 'UTF8')), 'hex')
WHERE listing_key IN (2021, 2022);
