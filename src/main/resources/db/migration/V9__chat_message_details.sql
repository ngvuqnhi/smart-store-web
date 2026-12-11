-- Phần đi kèm câu trả lời của trợ lý AI (các bước đã làm, bảng sản phẩm gợi ý kèm mã sản phẩm/tin đăng của web),
-- trước đây chỉ giữ trong RAM nên mất khi server khởi động lại. NULL với tin của người dùng và câu trả lời mẫu.
ALTER TABLE app.chat_messages ADD COLUMN details jsonb;
ALTER TABLE app.chat_messages
    ADD CONSTRAINT chat_messages_details_object CHECK (details IS NULL OR jsonb_typeof(details) = 'object');
