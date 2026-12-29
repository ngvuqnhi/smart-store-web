-- Phiên AI của mỗi hội thoại (29/12/2026, brief AI mục 5): trước đây chỉ giữ trong RAM nên khởi động lại server thì
-- AI mất ngữ cảnh các lượt trước. Nội dung phiên nằm ở dịch vụ AI; web chỉ giữ mã phiên, token (chỉ dùng phía server,
-- không trả xuống trình duyệt) và version AI trả về lần cuối. NULL khi hội thoại chưa hỏi AI.
ALTER TABLE app.chat_conversations ADD COLUMN ai_session_id varchar(100);
ALTER TABLE app.chat_conversations ADD COLUMN ai_session_token varchar(200);
ALTER TABLE app.chat_conversations ADD COLUMN ai_version bigint;
ALTER TABLE app.chat_conversations
    ADD CONSTRAINT chat_conversations_ai_session CHECK (
        (ai_session_id IS NULL AND ai_session_token IS NULL AND ai_version IS NULL)
        OR (ai_session_id IS NOT NULL AND ai_session_token IS NOT NULL AND ai_version >= 0));
