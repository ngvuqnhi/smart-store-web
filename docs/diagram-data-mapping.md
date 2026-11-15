# Đối chiếu use case → ERD → schema

Đối chiếu code ngày **05/11/2026** theo [use-case-final.drawio](diagrams/use-case-final.drawio). Đối chiếu đủ **25 use case**; không suy ra mỗi chức năng hoặc actor phải có một bảng riêng.

Bảng mô tả cả phạm vi đích và mức triển khai hiện tại; “đã có” vẫn dùng catalog mẫu trong PostgreSQL.

| Use case | Dữ liệu liên quan | Cách đáp ứng trong mô hình | Trạng thái hiện tại |
| --- | --- | --- | --- |
| Xem danh sách sản phẩm | categories, products, product_variants, offers | Đọc catalog/giá đã đồng bộ; không cần bảng danh sách. | Đã có; HTML chưa phân trang, API phân trang sau khi tải dữ liệu. |
| Tìm kiếm sản phẩm | products, product_variants; events | Tìm theo tên/hãng/thông số. Ghi search nếu tracking được phép. | Đã có tìm kiếm không dấu, khớp các từ trên tên/hãng/danh mục/biến thể. |
| Lọc sản phẩm | categories, product_variants.specs, offers | Lọc theo danh mục, cấu hình, giá và tình trạng; không tạo bảng bộ lọc. | Catalog lọc danh mục/còn hàng; ngân sách và cấu hình thuộc API đề xuất. |
| Sắp xếp sản phẩm | products, offers | Sắp thứ tự kết quả; không tạo bảng sắp xếp. | Đã có giá tăng/giảm; featured hiện theo product id. |
| Xem chi tiết sản phẩm | products, product_variants, offers; events | Xem mẫu và chọn cấu hình; ghi product_view theo tùy chọn tracking. | Đã có chọn biến thể trên trang chi tiết. |
| So sánh giá cùng biến thể giữa các nhà cung cấp | product_variants, offers, suppliers | Chỉ so sánh chào bán cùng variant_id. | Đã có; bảng so sánh dùng biến thể mặc định, chi tiết cho đổi cấu hình. |
| Xem lịch sử giá | offers, price_history | Đọc mốc giá/tình trạng theo chào bán và recorded_at. | Đã có danh sách mốc giá; chưa vẽ biểu đồ. |
| Xem thông tin nhà cung cấp | suppliers, offers | Nhà cung cấp là dữ liệu nguồn, không có tài khoản thao tác. | Đã có dữ liệu sáu nguồn mẫu; NVT đã xác nhận là Thuận Computer (mã nvt). |
| Nhận đề xuất sản phẩm và nhà cung cấp | recommendation_requests, recommendation_results; catalog | Lưu nhu cầu, bộ lọc, ngân sách và kết quả offer. Khách có user_id NULL. | Bộ lọc FALLBACK, tối đa 10 offer; needsText chỉ lưu, chưa diễn giải. |
| Mở trang sản phẩm tại nhà cung cấp | offers.source_url; events | Chuyển ra trang nguồn; outbound_click là sự kiện, không phải giao dịch. | Đã có redirect; URL seed là example.com, không phải link mua thật. |
| Đăng ký tài khoản | users | Tạo CUSTOMER, mật khẩu băm; email duy nhất không phân biệt hoa thường. | Đã có; không tự đăng nhập sau đăng ký. |
| Đăng nhập | users; phiên ở tầng ứng dụng | Kiểm tra tài khoản ACTIVE và tạo phiên. Không biến Đăng nhập thành một thực thể nghiệp vụ riêng. | Đã có Spring Security session. |
| Đăng xuất | phiên ở tầng ứng dụng | Hủy phiên; không xóa users, carts hoặc lịch sử. Bảng session phụ thuộc lựa chọn triển khai. | Đã có POST logout và CSRF. |
| Quản lý giỏ nhu cầu | carts, cart_items, offers | Giỏ theo tài khoản, lưu database; số lượng nhu cầu 1–99, không giữ hàng. | Đã lưu DB theo tài khoản, không có giỏ guest. |
| Xem lịch sử đã xem và lịch sử đề xuất | events, recommendation_requests, recommendation_results | Lịch sử xem và đề xuất theo user_id từ phiên xác thực; không xóa sau đồng bộ DE. | Profile hiện 50 events mọi loại và 100 request gần nhất; chưa có danh sách sản phẩm đã xem riêng hoặc nút tải thêm. |
| Xem lại và tiếp tục hội thoại | chat_conversations, chat_messages, chat_message_products | Chỉ tài khoản sở hữu xem/tiếp tục; giữ thứ tự tin nhắn. | Đã có lịch sử và tiếp tục; UI chưa có nút tạo hội thoại mới khi đã có lịch sử. |
| Cập nhật hồ sơ và tùy chọn theo dõi hành vi | users.full_name, users.tracking_opt_out | Cập nhật hồ sơ/tùy chọn; không cho người dùng tự đổi role. | Đã có fullName/trackingOptOut; chưa đổi email/mật khẩu. |
| Chat tư vấn sản phẩm | chat_conversations, chat_messages | Lưu nội dung USER/ASSISTANT, model và thứ tự; AI là tích hợp ngoài, không phải tài khoản nhà bán. | Trả lời kịch bản sample-script-v1; chưa nối AI. |
| Cá nhân hóa đề xuất | users, events, recommendation_requests, recommendation_results | Chỉ áp dụng khi được phép và đủ dữ liệu; lưu personalized tại thời điểm yêu cầu. | Chưa triển khai; personalized luôn false. |
| Xem thẻ sản phẩm trong câu trả lời | chat_message_products, products | Quan hệ N–N có position; chỉ gắn thẻ cho tin ASSISTANT. | Đã có tối đa 3 thẻ từ provider mẫu, chưa phải kết quả AI. |
| Xem thống kê hoạt động website | events, users, recommendation_requests; catalog | Tổng hợp dữ liệu hiện có, chưa cần bảng dashboard; click không chứng minh doanh thu. | Đã có 5 số đếm cơ bản; chưa có báo cáo phân tích chi tiết. |
| Quản lý tài khoản và phân quyền | users.role, users.status | ADMIN quản lý tài khoản/phân quyền CUSTOMER/ADMIN; không có SELLER. | Đã có role/status; API trả tối đa 200 tài khoản. |
| Kiểm tra dữ liệu đã đồng bộ và thời điểm cập nhật giá | serving.*; offers.crawled_at/updated_at | Giám sát nguồn, dữ liệu và độ mới; sửa dữ liệu nguồn thuộc DE. | Đã có số offers và timestamp theo nguồn từ dữ liệu mẫu; chưa có cảnh báo chất lượng/tác vụ sửa catalog. |
| Đồng bộ catalog và giá từ Gold vào Serving DB | categories, products, product_variants, suppliers, offers, price_history | Pipeline upsert theo ID ổn định; cập nhật offer/lịch sử trong transaction; web chỉ đọc. | Chưa có pipeline; hiện chỉ seed Flyway dev/test. |
| Gửi sự kiện hành vi sang hệ thống DE | events.id, events.synced_at | Gửi DE, chống trùng theo ID, đánh dấu đồng bộ; giữ lịch sử trong database. | Chưa có worker; events lưu DB, synced_at vẫn NULL. |

## Ánh xạ ERD Chen sang bảng

ERD có **12 thực thể và 16 quan hệ**. Schema có **15 bảng và 13 FK** (6 tham chiếu từ app tới catalog là mã logic, không có FK vì catalog thật nằm ở schema public của pipeline). Ba quan hệ N–N có thuộc tính sinh thêm bảng liên kết:

| Quan hệ Chen | Bảng liên kết | Khóa chính |
| --- | --- | --- |
| GIỎ NHU CẦU — CHỨA — CHÀO BÁN | app.cart_items | (cart_id, offer_id) |
| YÊU CẦU ĐỀ XUẤT — ĐỀ XUẤT — CHÀO BÁN | app.recommendation_results | (request_id, offer_id) |
| TIN NHẮN — NHẮC ĐẾN — SẢN PHẨM | app.chat_message_products | (message_id, product_id) |

LỊCH SỬ GIÁ là thực thể yếu: recorded_at chỉ phân biệt mốc trong một chào bán; khóa quan hệ đầy đủ là (offer_id, recorded_at). Các quan hệ 1–N ánh xạ FK vào phía N; quan hệ một người có tối đa một giỏ dùng carts.user_id NOT NULL UNIQUE. Khách chưa đăng ký không có dòng users bắt buộc; events và recommendation_requests cho phép user_id NULL.

[ERD Chen mới](diagrams/erd-chen-final.drawio) · [Schema mới](diagrams/schema-decimal.drawio). SQL/API/backend mẫu đã triển khai, phiên Spring Security ở bộ nhớ ứng dụng. Đề xuất hiện dùng bộ lọc FALLBACK, personalized=false; chat trả lời theo kịch bản. Đồng bộ Gold, gửi DE và cá nhân hóa vẫn chưa triển khai. Bản vẽ thể hiện phạm vi hoàn thiện của đồ án.
