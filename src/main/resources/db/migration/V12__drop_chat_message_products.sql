-- Gộp một cách lưu sản phẩm trợ lý gợi ý (24/12/2026): sản phẩm nằm trong chat_messages.details (V9) cùng các bước
-- và lý do. Bảng gắn sản phẩm của V1 chỉ còn chế độ trả lời mẫu (khi web chưa nối AI) ghi vào, chế độ này đã gỡ.
-- Tin nhắn cũ giữ nguyên nội dung, chỉ bỏ danh sách link sản phẩm kèm theo. Chỉ mục của bảng bị xóa cùng bảng.
DROP TABLE app.chat_message_products;
