-- CHỈ DEV/TEST. Mô phỏng dữ liệu thật (Supabase 23/11/2026): Phong Vũ đăng cùng một màn hình thành nhiều SKU trùng tên
-- tuyệt đối (máy trưng bày/demo, giá khác nhau), cùng product_group_key với tin CellphoneS. Web phải hiện một thẻ và mỗi
-- nhà bán một dòng giá. Kèm hai tin Phúc Anh trùng tên mà pipeline chưa gom nhóm.
INSERT INTO public.products (product_key, product_name, brand, description, category_key, product_group_key, is_active,
                             image_url)
VALUES
    (211, 'Màn hình ASUS VY249HGR 120HZ 24 inch', 'ASUS', NULL, 18, 610, true,
     'https://cdn2.cellphones.com.vn/x/media/catalog/product/vy249hgr.png'),
    (212, 'Màn hình LCD ASUS VY249HGR 23.8”/ FHD/ IPS/ HDMI/ VGA/ 120Hz/ 1ms/ ĐEN', 'ASUS', NULL, 18, 610, true, NULL),
    (213, 'Màn hình LCD ASUS VY249HGR 23.8”/ FHD/ IPS/ HDMI/ VGA/ 120Hz/ 1ms/ ĐEN', 'ASUS', NULL, 18, 610, true, NULL),
    (214, 'Màn hình  LCD ASUS VY249HGR 23.8”/ FHD/ IPS/ HDMI/ VGA/ 120Hz/ 1ms/ đen', 'ASUS', NULL, 18, 610, true, NULL),
    (215, 'Chuột Logitech M331 Silent Plus Đen', 'Logitech', NULL, NULL, NULL, true, NULL),
    (216, 'Chuột Logitech M331 Silent Plus Đen', 'Logitech', NULL, NULL, NULL, true, NULL);

INSERT INTO public.product_listings (listing_key, product_key, retailer_key, source_item_id, product_url,
                                     first_seen_at, last_seen_at, is_active)
VALUES
    (2011, 211, 1, 'vy249hgr', 'https://example.com/cellphones/vy249hgr', now(), now(), true),
    (2012, 212, 4, 'vy249hgr-demo-1', 'https://example.com/phongvu/vy249hgr-demo--s1', now(), now(), true),
    (2013, 213, 4, 'vy249hgr-demo-2', 'https://example.com/phongvu/vy249hgr-demo--s2', now(), now(), true),
    (2014, 214, 4, 'vy249hgr-demo-3', 'https://example.com/phongvu/vy249hgr-demo--s3', now(), now(), true),
    (2015, 215, 3, 'm331-a', 'https://example.com/phucanh/m331-a', now(), now(), true),
    (2016, 216, 3, 'm331-b', 'https://example.com/phucanh/m331-b', now(), now(), true);

INSERT INTO public.product_listing_snapshots (listing_observation_key, listing_key, date_key, crawl_batch_key,
        observed_at, price, original_price, currency, stock_quantity, is_pre_order, buying_options, price_status,
        stock_status, is_current)
VALUES
    (30011, 2011, 20261101, 'sample-current', '2026-11-01 15:30:00+00', 2290000, NULL, 'VND', 4, false,
     '["FIXED_PRICE"]'::jsonb, 'OK', 'REPORTED', true),
    -- Tin rẻ nhất hết hàng: dòng Phong Vũ phải là tin mua được rẻ nhất (213), không phải tin rẻ nhất.
    (30012, 2012, 20261101, 'sample-current', '2026-11-01 07:46:00+00', 1590000, NULL, 'VND', 0, false,
     '["FIXED_PRICE"]'::jsonb, 'OK', 'REPORTED', true),
    (30013, 2013, 20261101, 'sample-current', '2026-11-01 07:46:00+00', 1690000, NULL, 'VND', 1, false,
     '["FIXED_PRICE"]'::jsonb, 'OK', 'REPORTED', true),
    (30014, 2014, 20261101, 'sample-current', '2026-11-01 07:46:00+00', 2490000, NULL, 'VND', 1, false,
     '["FIXED_PRICE"]'::jsonb, 'OK', 'REPORTED', true),
    (30015, 2015, 20261101, 'sample-current', '2026-11-01 11:00:00+00', 289000, NULL, 'VND', 9, false,
     '["FIXED_PRICE"]'::jsonb, 'OK', 'REPORTED', true),
    (30016, 2016, 20261101, 'sample-current', '2026-11-01 11:00:00+00', 299000, NULL, 'VND', 9, false,
     '["FIXED_PRICE"]'::jsonb, 'OK', 'REPORTED', true);
