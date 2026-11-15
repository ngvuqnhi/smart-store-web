# Mô hình dữ liệu

Thiết kế ngày **04/11/2026**, đối chiếu SQL/code ngày **05/11/2026**, đối chiếu 25 chức năng trong [use-case-final.drawio](diagrams/use-case-final.drawio). [V1__init_schema.sql](../src/main/resources/db/migration/V1__init_schema.sql) đã đồng bộ 15 bảng, kiểu tiền, biến thể, lịch sử và hội thoại; Flyway đã bật. Backend JDBC chạy dữ liệu mẫu, AI/Gold và worker gửi DE chưa nối. Sơ đồ vẫn mô tả đầy đủ phạm vi đồ án, bao gồm cá nhân hóa chưa triển khai. SQL V1 trước đây chỉ là bản nháp chưa chạy; từ khi bật Flyway, thay đổi mới phải dùng migration tiếp theo.

- [Schema quan hệ](diagrams/schema-decimal.drawio): 15 bảng, 13 khóa ngoại; sheet 1 có toàn bộ cột, các sheet sau trình bày chi tiết.
- [ERD Chen](diagrams/erd-chen-final.drawio): 12 thực thể, 16 quan hệ; thể hiện thuộc tính nghiệp vụ và min–max.
- [Đối chiếu 25 use case với dữ liệu](diagram-data-mapping.md).
- [Rà soát mô hình và các quyết định](diagram-review.md), [dữ liệu cần từ Gold](gold-data-requirements.md).

## Phạm vi và quyền ghi

| Schema | Bên ghi | Nội dung |
| --- | --- | --- |
| `serving` | Hiện: seed Flyway dev/test; mục tiêu: pipeline Gold | Danh mục, sản phẩm, biến thể, 6 nhà cung cấp, chào bán và lịch sử giá. Web chỉ đọc. |
| `app` | Website | Tài khoản, giỏ nhu cầu, sự kiện, yêu cầu/kết quả đề xuất và hội thoại. |

Website hỗ trợ tìm kiếm, so sánh, đề xuất và chuyển sang trang nhà cung cấp để mua. Không có tài khoản nhà bán, duyệt giá, đơn hàng, thanh toán hoặc vận chuyển. Admin quản lý tài khoản, xem thống kê và giám sát dữ liệu đồng bộ; không sửa trực tiếp catalog/giá của pipeline.

Bộ mẫu hiện có sáu nguồn: FPT Shop, CellphoneS, PhongVũ, Thuận Computer, Hoàng Hà Mobile, Phúc Anh. Đã xác nhận NVT là Thuận Computer; giữ supplier_id `nvt` để bảo toàn tham chiếu. Đây là dữ liệu nhà cung cấp, không phải sáu tài khoản đăng nhập.

## Các bảng

| Bảng | Vai trò và khóa chính |
| --- | --- |
| `serving.categories` | Danh mục, PK `id varchar(40)` ổn định; hiện từ seed, sau này do pipeline quản lý. |
| `serving.products` | Mẫu sản phẩm chuẩn hóa, PK `id varchar(120)`, FK `category_id`. |
| `serving.product_variants` | Cấu hình của mẫu sản phẩm, PK UUID `id`, FK `product_id`, UQ `(product_id, variant_key)`; thông số `specs jsonb`. |
| `serving.suppliers` | Sáu nguồn crawl, PK `id varchar(40)`; website, logo, địa điểm và trạng thái hoạt động. |
| `serving.offers` | Chào bán của một nhà cung cấp cho một biến thể, PK UUID `id`; UQ `(variant_id, supplier_id)`; giá, tình trạng, link mua và thời điểm crawl/đồng bộ. |
| `serving.price_history` | Mốc thay đổi giá/tình trạng, PK `(offer_id, recorded_at)`; `recorded_at` là thời điểm quan sát nguồn. |
| `app.users` | PK UUID `id`; email duy nhất không phân biệt hoa thường, tên, mật khẩu băm, role CUSTOMER/ADMIN, status ACTIVE/LOCKED, `tracking_opt_out`. |
| `app.carts` | PK UUID `id`; FK NN UQ `user_id`: tối đa một giỏ cho mỗi tài khoản. Không có giỏ ẩn danh trong phạm vi đã chốt. |
| `app.cart_items` | PK `(cart_id, offer_id)`; số lượng nhu cầu và thời điểm thêm. |
| `app.events` | PK UUID `id` giữ nguyên khi retry; FK tùy chọn tới user/product/offer; session, loại sự kiện, payload, thời điểm phát sinh/nhận/đồng bộ. |
| `app.recommendation_requests` | PK UUID `id`; user/category có thể NULL; session, ngân sách, `needs_text`, `preferences`, `personalized`, model, trạng thái và thời điểm yêu cầu. |
| `app.recommendation_results` | PK `(request_id, offer_id)`; vị trí, điểm, lý do, giá tại thời điểm đề xuất; UQ `(request_id, position)`. |
| `app.chat_conversations` | PK UUID `id`; FK NN `user_id`, tiêu đề và thời điểm tạo/cập nhật. |
| `app.chat_messages` | PK UUID `id`; FK NN `conversation_id`; thứ tự, sender USER/ASSISTANT, nội dung, model, thời điểm; UQ `(conversation_id, sequence_no)`. |
| `app.chat_message_products` | PK `(message_id, product_id)`; vị trí thẻ, UQ `(message_id, position)`. |

## Các quyết định dữ liệu

**Sản phẩm → biến thể → chào bán.** Tên mẫu/hãng thuộc sản phẩm; RAM/dung lượng/màu và cấu hình thuộc biến thể; giá, nhà cung cấp và link mua thuộc chào bán. Chỉ so sánh cùng biến thể; chỉ xét hàng mới. Các dòng catalog chưa có biến thể/chào bán được phép tồn tại khi nạp dữ liệu, nhưng không được coi là kết quả mua hợp lệ.

**Chốt theo góp ý: tiền dùng `NUMERIC(19,2)`, đơn vị VND; phía Java dùng `BigDecimal`.** Áp dụng đồng bộ cho `offers.price`, `offers.original_price`, `price_history.price`, `recommendation_results.price_snapshot` và `recommendation_requests.max_budget`. Giá nguyên như 25990000 được lưu dưới dạng 25990000.00; không dùng FLOAT/DOUBLE cho tiền. Giá có giá trị phải dương; `NULL` nghĩa là chưa biết, không dùng số 0 thay dữ liệu thiếu. Giá gốc nếu có phải dương và không nhỏ hơn giá bán khi giá bán đã biết. `price_snapshot` của kết quả đề xuất phải dương; `max_budget` nếu có phải không âm.

**Biểu tượng danh mục là URL ảnh.** Dùng `categories.icon_url TEXT NULL`, thay cho `icon VARCHAR(40)`. `sort_order SMALLINT NOT NULL` là thứ tự hiển thị. ID vẫn là mã chuỗi ổn định do Gold cấp. Ví dụ theo thứ tự cột: `laptop`, `Laptop`, `Máy tính xách tay`, `https://example.com/icons/laptop.png`, `1`, `true`, `2026-11-04 14:30:00+07` (URL chỉ minh họa). SQL/API đã có icon_url, nhưng giao diện hiện dùng SVG nội bộ theo category ID; chưa render URL ảnh này. `updated_at` giữ `TIMESTAMPTZ`; `MM-DD-YYYY` là định dạng hiển thị, không thay thế kiểu ngày giờ lưu trữ.

**Tồn kho là trạng thái.** `availability`: IN_STOCK / LOW_STOCK / OUT_OF_STOCK / UNKNOWN. Số lượng trong giỏ là nhu cầu 1–99, không giữ hàng và không chứng minh số lượng tồn kho.

**ID ổn định, giữ dữ liệu tham chiếu.** Seed hiện có ID cố định. Khi nối Gold, pipeline phải cấp và tái sử dụng UUID biến thể/chào bán giữa các lần chạy; default gen_random_uuid() trong DDL không tự bảo đảm ID ổn định khi nạp lại. Không tạo lại ID theo mỗi lần crawl; không xóa rồi nạp lại. Dùng `active=false` khi ngừng bán. Không cascade xóa catalog vào giỏ, lịch sử hoặc hội thoại.

**Quy tắc dự kiến khi nối pipeline (chưa có job thực thi).** `crawled_at` là lúc crawler đọc nguồn; `updated_at` là lúc áp dụng vào serving. Chỉ áp dụng quan sát mới hơn. Upsert offer và thêm mốc lịch sử khi giá/tình trạng đổi trong cùng transaction; PK lịch sử chống trùng khi retry. Không gọi là realtime nếu chưa có cam kết tần suất.

**Đề xuất lưu cả đầu vào và đầu ra.** `needs_text` chứa nhu cầu tự nhập, có thể NULL nếu chỉ chọn ngân sách/bộ lọc. `preferences` là JSON object đã được kiểm tra cấu trúc, mặc định `{}`. `personalized` ghi việc có dùng cá nhân hóa ở thời điểm yêu cầu, không được suy ra chỉ từ việc có `user_id`. Chỉ dùng cá nhân hóa khi có phiên, được cho phép và đủ dữ liệu. Khách có thể nhận đề xuất chung với `user_id=NULL`; lịch sử thành viên truy vấn theo tài khoản xác thực. Không cho client tự khai `user_id` hoặc cờ cá nhân hóa.

**Lịch sử lưu bền vững.** `events` hiện hỗ trợ lịch sử hoạt động/dashboard và được lưu chờ gửi DE; chưa có worker gửi. `synced_at` đánh dấu đã đồng bộ, không có nghĩa phải xóa. Chính sách lưu/xóa cần chốt riêng. Khi có cả `product_id` và `offer_id`, service phải kiểm tra chúng khớp qua biến thể. Tracking tôn trọng opt-out; click ra nhà cung cấp không phải đơn hàng.

**Hội thoại theo tài khoản.** Thứ tự tin nhắn dùng `sequence_no > 0`; thẻ sản phẩm chỉ thuộc tin ASSISTANT và tham chiếu ID hợp lệ. ChatService chỉ gắn thẻ vào tin ASSISTANT vừa tạo và bỏ mã sản phẩm không có hoặc đã ngừng bán; FK bảo đảm product tồn tại. DB chưa có trigger ngăn ghi trực tiếp thẻ cho tin USER. Thẻ chat không đồng nghĩa kết quả xếp hạng chào bán.

**Phiên đăng nhập là hạ tầng ứng dụng.** Hiện Spring Security dùng session trong bộ nhớ ứng dụng, timeout 30 phút; cookie HttpOnly, SameSite=Lax, Secure ở prod. Restart cần đăng nhập lại, dữ liệu nghiệp vụ trong DB vẫn còn. Chưa dùng JDBC session nên không thêm bảng session. Đăng xuất hủy phiên, không xóa tài khoản/giỏ/lịch sử.

## Khóa, chỉ mục và phần chờ tích hợp

PK/UQ và các cột tùy chọn thể hiện đầy đủ trên schema. PK ngầm bắt buộc không NULL. JSON `specs`, `payload`, `preferences` phải là object. Chỉ mục hiện có trong V1:

- Catalog: `products(category_id)`, `product_variants(product_id)` (đã có tiền tố UQ), GIN `product_variants.specs`, `offers(variant_id, price)` và `offers(supplier_id)`.
- Lịch sử: `price_history(offer_id, recorded_at)` có tiền tố PK phục vụ truy vấn theo chào bán.
- Tài khoản/hành vi: unique index `lower(users.email)`; `events(user_id, occurred_at)`, `events(session_key, occurred_at)`, index FK và partial index received_at WHERE synced_at IS NULL.
- Đề xuất/chat/giỏ: đã thêm chỉ mục phía FK chưa được bao phủ bởi tiền tố PK/UQ, đặc biệt `offer_id`, `product_id`, `user_id` ở bảng con.

PostgreSQL không tự tạo index cho cột phía tham chiếu chỉ vì có FK; CHECK cũng không thích hợp để kiểm tra dữ liệu ở bảng khác. Xem [PostgreSQL — Constraints](https://www.postgresql.org/docs/current/ddl-constraints.html).

SQL, API và backend mẫu đã đồng bộ. preferences hiện hỗ trợ brand/ram/storage. Còn cần chốt cấu hình biến thể và khóa ghép Gold, lịch crawl, hợp đồng ID/điểm của AI, chính sách lưu lịch sử và cơ chế phiên khi chạy nhiều instance. SQL đã giới hạn score trong 0–100 khi khác NULL; provider mẫu luôn trả NULL. Hợp đồng AI phải ánh xạ đúng thang này hoặc cần migration đổi ràng buộc. SQL cho phép SUCCESS/FALLBACK/FAILED nhưng service hiện chỉ ghi FALLBACK; không có cá nhân hóa dù cột personalized đã tồn tại.

## Dữ liệu mẫu và kiểm thử

`db/dev/V2__sample_catalog.sql` chỉ chạy ở dev/test: 8 danh mục, 14 sản phẩm, 19 biến thể, 6 nhà cung cấp, 114 offers và 228 mốc lịch sử. Tất cả giá/tình trạng là giả lập, link dùng example.com. Tài khoản dev/test do DemoAccounts tạo nếu chưa có, không ghi đè tài khoản. Prod không seed nếu chỉ bật profile prod với cấu hình hiện hành; không bật kèm dev/test. V2 dùng cho seed và V3 đổi tên nguồn ở dev/test, nên migration chung tiếp theo phải dùng số chưa trùng (từ V4), không sửa V1/V2 đã áp dụng. V3 trong db/dev cập nhật tên nguồn `nvt` thành Thuận Computer; giữ nguyên ID và các URL mẫu.

`python3 scripts/check-schema.py` đối chiếu mọi cột/kiểu/nullability và 13 FK của SQL với các sheet schema. Tests chạy PostgreSQL thật, không dùng H2; xem [README](../README.md). Không tự xóa/reset database cũ. Runtime web chỉ đọc serving về mặt code; quyền DB riêng cho migration/pipeline/runtime phải được provision trước triển khai thật.
## Production catalog

Production reads the Supabase `public` tables directly. Flyway owns only `app` tables and
never creates, updates, or deletes public catalog data. Catalog keys are strings:
`category_key`, `product_key`, `retailer_key`, and `listing_key`. A
`product_listings` row is the product variant; its current price and stock come from
`product_listing_snapshots` where `is_current` is true.
