-- Gỡ chức năng Đề xuất AI (13/12/2026): người dùng hỏi trợ lý AI ở trang /assistant thay cho form đề xuất.
-- Xóa hai bảng yêu cầu/kết quả đề xuất (cùng chỉ mục, khóa ngoại của chúng) và lịch sử xem trang đề xuất;
-- loại sự kiện recommendation_view không còn được nhận.
DROP TABLE app.recommendation_results;
DROP TABLE app.recommendation_requests;

DELETE FROM app.events WHERE event_type = 'recommendation_view';
ALTER TABLE app.events DROP CONSTRAINT events_event_type_check;
ALTER TABLE app.events ADD CONSTRAINT events_event_type_check
    CHECK (event_type IN ('page_view','product_view','search','add_to_cart','chatbot_open','outbound_click'));
