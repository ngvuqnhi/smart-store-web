-- Xóa schema serving (21/12/2026): thiết kế catalog cũ do V1 tạo; từ 13/11 web đọc catalog ở public do pipeline ghi.
-- Sáu bảng categories, products, product_variants, suppliers, offers, price_history luôn trống và không có bảng nào
-- ngoài serving tham chiếu tới. Ở dev/test, db/dev (V2–V5) đã chép dữ liệu mẫu sang public trước bước này.
DROP SCHEMA serving CASCADE;
