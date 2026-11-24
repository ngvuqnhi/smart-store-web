-- CHỈ DEV/TEST. Bản sao theo dữ liệu Supabase ngày 21/11/2026: pipeline không còn ghi category_status = 'active'
-- (danh mục cấu hình là CONFIGURED_UNVERIFIED, danh mục gốc của nhà bán là UNKNOWN) và gắn nhiều sản phẩm thẳng vào
-- danh mục gốc không có danh mục cha (ví dụ laptop, computer_monitors). Đánh số 5.1 để không trùng migration chung V6.
UPDATE public.categories SET category_status = 'CONFIGURED_UNVERIFIED';

-- Màn hình thành danh mục gốc của nhà bán: không có cha, sản phẩm gắn trực tiếp.
UPDATE public.categories
SET parent_category_key = NULL, category_status = 'UNKNOWN', category_level = NULL, category_path = NULL
WHERE category_key = 18;
