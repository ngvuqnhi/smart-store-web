-- CHỈ DEV/TEST. Thông số kiểu CellphoneS trên Supabase (21/11/2026): tên là mã (laptop_ram, ports_slots...) lẫn với
-- dữ liệu kỹ thuật của trang gốc (url_path, flash_sale_price, ảnh .png), giá trị có <br> và HTML; mô tả để trống,
-- "điểm nổi bật" nằm trong key_selling_points. Sản phẩm 202 (Phúc Anh, cùng model) không có thông số nào, giống
-- Phong Vũ: web mượn thông số của tin đăng cùng model.
INSERT INTO public.product_specifications (product_spec_key, product_key, attribute_key, spec_name, normalized_value,
                                           raw_value, spec_unit, source)
VALUES
    (90001, 201, NULL, 'url_path', NULL, 'laptop-asus-tuf-gaming-a16.html', NULL, 'sample'),
    (90002, 201, NULL, 'flash_sale_price', NULL, '0.0000', NULL, 'sample'),
    (90003, 201, NULL, 'image', NULL, '/t/u/tuf-a16.png', NULL, 'sample'),
    (90004, 201, NULL, 'bluetooth', NULL, 'Bluetooth 5.3', NULL, 'sample'),
    (90005, 201, NULL, 'cpu', NULL, 'AMD Ryzen 7 170 (8 lõi / 16 luồng)', NULL, 'sample'),
    (90006, 201, NULL, 'laptop_ram', NULL, '16GB', NULL, 'sample'),
    (90007, 201, NULL, 'ports_slots', NULL, '1 x USB-C <br> 2 x USB-A<br>1 x HDMI 2.1', NULL, 'sample'),
    (90008, 201, NULL, 'laptop_khe_doc_the_nho', NULL, 'True', NULL, 'sample'),
    (90009, 201, NULL, 'ipad_am_thanh', NULL, 'no_selection', NULL, 'sample'),
    (90010, 201, NULL, 'key_selling_points', NULL,
     '<ul><li>Hiệu năng xử l&yacute; mạnh mẽ</li><li>Màn hình 165Hz</li></ul><script>alert(1)</script>', NULL, 'sample');
