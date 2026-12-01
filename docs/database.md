# Mô hình dữ liệu

Cập nhật **01/12/2026** theo code và dữ liệu thật trên Neon (database `web_app`, chép nguyên từ Supabase ngày 24/11). Web đọc catalog từ các bảng `public` do pipeline của nhóm dữ liệu ghi, và chỉ ghi vào schema `app` của mình. Sơ đồ [schema-decimal.drawio](diagrams/schema-decimal.drawio) và [ERD Chen](diagrams/erd-chen-final.drawio) vẽ theo mô hình này (cập nhật 23/11); thiết kế ban đầu ngày 04/11 (catalog riêng trong schema `serving`: sản phẩm → biến thể → chào bán) và lý do thay đổi được ghi trong [diagram-review.md](diagram-review.md).

- [Đối chiếu 28 use case với dữ liệu](diagram-data-mapping.md), [dữ liệu cần từ nhóm dữ liệu](gold-data-requirements.md).
- Cách web đọc và hiển thị catalog: [architecture.md](architecture.md).

## Phạm vi và quyền ghi

| Schema | Bên ghi | Nội dung |
| --- | --- | --- |
| `public` | Pipeline (nhóm dữ liệu) | Catalog thật: danh mục, nhà bán, sản phẩm, tin đăng, lịch sử giá, thông số. **Web chỉ đọc.** Pipeline ghi vào đây khi còn ở Supabase; trên Neon chưa có bên cập nhật (xem dưới). |
| `app` | Website (Flyway `db/migration`) | Tài khoản, giỏ nhu cầu, sự kiện, yêu cầu/kết quả đề xuất, hội thoại, hồ sơ sở thích, sản phẩm yêu thích. |
| `serving` | Không ai | Còn sót từ thiết kế cũ do V1 tạo; trên database dùng chung 6 bảng đều trống và không bảng nào tham chiếu. Ở dev/test, `db/dev` V2–V4 vẫn nạp catalog mẫu vào đây rồi V5 chép sang bản sao `public`. |

## Database dùng chung (Neon)

Từ 24/11 nhóm dùng Neon (project "IT Advisor", nhánh `develop`, Postgres 18) thay Supabase. Mỗi nhóm một database:

| Database | Của | Role | Nội dung |
| --- | --- | --- | --- |
| `web_app` | Web | `webui_app`: web chạy, Flyway, chủ mọi bảng | `public`, `app`, `serving` chép nguyên từ Supabase: 29 bảng, số dòng, index, ràng buộc và giá trị sequence khớp nguồn. |
| `serving-db` | Nhóm AI | `gold_sync` ghi, `ai_readonly` đọc | `catalog_product`, `catalog_offer`, `catalog_attribute`, `sync_run` do pipeline Gold đồng bộ. Web không đọc. |

- **Catalog của web chưa được cập nhật tự động.** Pipeline Gold hiện ghi vào `serving-db`, không ghi vào `web_app.public`, nên catalog web là bản chép ngày 24/11 (giá mới nhất ghi nhận 01/11). Nhóm cần chốt cách cập nhật: pipeline ghi thêm vào `web_app.public`, hoặc web đọc `serving-db` (khi đó `serving-db` phải có thêm nhóm model, giá của mọi tin đăng, lịch sử giá, nhà bán, cây danh mục và thông số đầy đủ).
- **Tách quyền là quy ước, chưa cưỡng chế.** Mọi role tạo trên console Neon đều thuộc `neon_superuser`, được đọc/ghi mọi bảng ở database nào nó kết nối được. `webui_app` được tạo bảng trong `public` của `web_app` nhờ chủ database (`serving-db_owner`) cấp `GRANT CREATE ON SCHEMA public TO webui_app`.
- **RLS.** 12 bảng `public` chép từ Supabase vẫn bật Row Level Security nhưng không có policy; `webui_app` là chủ bảng nên không bị chặn. Role khác (không có BYPASSRLS) muốn đọc phải có policy.

Website hỗ trợ tìm kiếm, so sánh, đề xuất và chuyển sang trang nhà bán để mua. Không có tài khoản nhà bán, đơn hàng, thanh toán hay vận chuyển. Admin quản lý tài khoản, xem thống kê và độ mới dữ liệu, không sửa catalog/giá của pipeline.

## Catalog đọc từ `public`

| Bảng | Web dùng để |
| --- | --- |
| `products` | Tên, hãng, mô tả, ảnh, danh mục; `product_group_key` gom cùng model ở các nhà bán (web chỉ so giá các tin cùng cấu hình trong nhóm). Pipeline tạo **một sản phẩm cho mỗi trang nhà bán** (26.299 sản phẩm = 26.299 tin đăng). |
| `product_listings` | Tin đăng của một nhà bán (= một chào bán): URL, ảnh, `retailer_key`. |
| `product_listing_snapshots` | Giá, giá gốc, tồn kho theo thời điểm quan sát. Web lấy bản `is_current`, nếu không có thì bản `observed_at` mới nhất. |
| `product_specifications` | Thông số (tên tiếng Việt, hoặc mã như `laptop_ram` của CellphoneS). |
| `categories` | Hai bộ danh mục cùng tồn tại (cấu hình và gốc của nhà bán); web gộp các mục trùng tên tiếng Việt. |
| `retailers` | Sáu nhà bán; `is_active` quyết định nhà bán có hiển thị hay không. |

Quy ước khi đọc (gom ở `CatalogRepository`):

- **Giá**: 0 hoặc NULL là chưa có giá. Tiền là `NUMERIC`, phía Java `BigDecimal`, đơn vị VND.
- **Tình trạng**: `is_pre_order` → đặt trước; `stock_status = REPORTED` kèm số lượng > 0 → còn hàng, = 0 → hết hàng; `stock_status` đã là `IN_STOCK`/`LOW_STOCK`/`OUT_OF_STOCK` thì giữ nguyên; còn lại là chưa rõ. **Mua được** = còn hàng hoặc sắp hết hàng (`LOW_STOCK`) và có giá, dùng chung cho lọc "Chỉ còn hàng", chào bán tốt nhất, đề xuất và giỏ (`Offer.BUYABLE`).
- **Cấu hình**: RAM, ổ cứng, CPU của tin đọc từ thông số (thiếu thì từ tên, `ProductConfig`). Tin cùng `product_group_key` nhưng khác cấu hình không được so giá hay mượn thông số của nhau.
- **`is_active`/`is_current` của sản phẩm và snapshot là cờ chất lượng Gold, không phải trạng thái bán** (nhóm dữ liệu xác nhận 22/11), nên web không lọc theo hai cờ này.
- **Khóa** (`product_key`, `listing_key`...) do pipeline cấp và đổi sau mỗi lần nạp lại, nên web không viết cứng khóa nào; `app` lưu khóa dạng chuỗi, không có khóa ngoại sang `public`.

## Bảng của web (`app`)

| Bảng | Vai trò và khóa chính |
| --- | --- |
| `app.users` | PK UUID `id`; email duy nhất không phân biệt hoa thường, `phone` (số di động 10 chữ số, duy nhất khi có), tên, mật khẩu băm, role CUSTOMER/ADMIN, status ACTIVE/LOCKED, `tracking_opt_out`, `email_verified_at`/`phone_verified_at` (V6). Đăng nhập được khi email **hoặc** số điện thoại đã xác thực; quên mật khẩu chỉ gửi mã tới kênh đã xác thực. Đổi email/số điện thoại/mật khẩu cần mật khẩu hiện tại, email/số mới phải nhập đúng mã mới được lưu; hai tài khoản thử không đổi được email. |
| `app.verification_codes` | PK UUID `id`; `user_id` (FK, xóa theo tài khoản), mục đích (VERIFY_EMAIL, VERIFY_PHONE, RESET_PASSWORD, CHANGE_EMAIL, CHANGE_PHONE), kênh EMAIL/SMS, `target` (email/số nhận mã), **bản băm BCrypt** của mã 6 chữ số, số lần nhập sai, `expires_at` (10 phút), `used_at`. Mã gửi sau đánh dấu mã cũ cùng mục đích là đã dùng (V6). |
| `app.carts` | PK UUID `id`; `user_id` duy nhất: tối đa một giỏ cho mỗi tài khoản, không có giỏ ẩn danh. |
| `app.cart_items` | PK `(cart_id, listing_key)`; số lượng nhu cầu 1–99 và thời điểm thêm. Món hết hàng, chưa có giá hoặc tin đã rời catalog vẫn được giữ, hiện ở mục "Sản phẩm không khả dụng" và không tính vào tổng; khách tự xóa. |
| `app.events` | PK UUID `id` giữ nguyên khi gửi lại; user tùy chọn, `product_key`/`listing_key`, session, loại sự kiện, payload, thời điểm phát sinh/nhận/đồng bộ. |
| `app.recommendation_requests` | PK UUID `id`; user/danh mục có thể NULL; ngân sách, `needs_text`, `preferences`, `personalized`, model, trạng thái, thời điểm. |
| `app.recommendation_results` | PK `(request_id, listing_key)`; vị trí (UQ theo yêu cầu), điểm, lý do, giá tại thời điểm đề xuất. |
| `app.chat_conversations` | PK UUID `id`; `user_id`, tiêu đề, thời điểm tạo/cập nhật. |
| `app.chat_messages` | PK UUID `id`; thứ tự `sequence_no` (UQ theo hội thoại), sender USER/ASSISTANT, nội dung, model, thời điểm. |
| `app.chat_message_products` | PK `(message_id, product_key)`; vị trí thẻ (UQ theo tin nhắn). |
| `app.favorites` | PK `(user_id, product_key)` (user_id FK, xóa theo tài khoản): sản phẩm yêu thích, mỗi sản phẩm một lần, tối đa 500 mục (kiểm tra ở service), thời điểm lưu (V8). `product_key` là mã logic tới `public.products`, không có FK. |
| `app.explicit_profiles` | PK `user_id` (FK, xóa theo tài khoản): tối đa một hồ sơ sở thích mỗi tài khoản (V7). `domains` 1–2 mã (mục đầu là chính), `preferred_brands` ≤ 3, `preferred_categories` ≤ 4 là mảng jsonb giữ thứ tự chọn; `budget_band` một trong 7 khoảng hoặc NULL; `profile_version` tăng mỗi lần lưu. Chưa có dòng là chưa làm khảo sát. Mã danh mục/thương hiệu lấy từ catalog, không có FK sang `public`. |

Chỉ mục trong V1: unique `lower(users.email)`; V6 thêm unique `users(phone) WHERE phone IS NOT NULL` và `verification_codes(user_id, purpose, created_at)`; chỉ mục cho các cột tham chiếu chưa nằm ở đầu PK/UQ (`listing_key`, `product_key`, `user_id`, `category_key`); `events(user_id, occurred_at)`, `events(session_key, occurred_at)`, `recommendation_requests(user_id, requested_at)` và partial index `events(received_at) WHERE synced_at IS NULL`.

## Các quyết định dữ liệu

**Tiền dùng `NUMERIC(19,2)`, VND; Java dùng `BigDecimal`.** Áp dụng cho `recommendation_results.price_snapshot` và `recommendation_requests.max_budget`. Không dùng FLOAT/DOUBLE cho tiền; NULL là chưa biết, không dùng 0 thay dữ liệu thiếu.

**Đề xuất lưu cả đầu vào và đầu ra.** `preferences` là JSON object đã kiểm tra cấu trúc (hiện hỗ trợ brand/ram/storage), mặc định `{}`. `personalized` hiện luôn false vì chưa có cá nhân hóa; client không tự khai `user_id` hay cờ này. SQL giới hạn score 0–100 khi khác NULL; đề xuất chọn bằng bộ lọc nên score NULL và trạng thái FALLBACK.

**Lịch sử sự kiện lưu bền vững.** `events` phục vụ lịch sử hoạt động và chờ gửi cho nhóm dữ liệu; chưa có worker gửi. `synced_at` đánh dấu đã đồng bộ, không có nghĩa phải xóa. Tracking tôn trọng opt-out; click sang nhà bán không phải đơn hàng.

**Hội thoại theo tài khoản.** Thẻ sản phẩm chỉ gắn vào tin ASSISTANT vừa tạo; ChatService bỏ mã sản phẩm không có trong catalog.

**Mã xác thực không lưu dạng đọc được.** Chỉ lưu bản băm, có hạn 10 phút, tối đa 5 lần nhập sai, chờ 60 giây mới gửi lại và tối đa 5 mã/giờ cho mỗi mục đích. Email và SMS chưa gửi thật (chỉ ghi log); khi có dịch vụ gửi thì thay `CodeSender`, không đổi bảng. Tài khoản có trước V6 được ghi `email_verified_at = created_at`.

**Phiên đăng nhập là hạ tầng ứng dụng.** Spring Security giữ session trong bộ nhớ, timeout 30 phút; cookie HttpOnly, SameSite=Lax, Secure ở prod. Khởi động lại thì phải đăng nhập lại, dữ liệu trong DB vẫn còn.

## Migration, dữ liệu mẫu và kiểm thử

- `db/migration` chạy ở mọi môi trường và chỉ tạo/sửa schema của web. V1 đã áp dụng trên Supabase ngày 13/11 (lịch sử Flyway chép sang Neon cùng dữ liệu, web không chạy lại V1): không sửa V1. V6 (25/11) thêm số điện thoại, thời điểm xác thực và bảng `verification_codes`. V7 (01/12) thêm bảng `explicit_profiles` cho khảo sát sở thích, V8 (01/12) thêm bảng `favorites` cho sản phẩm yêu thích; cả hai đã áp dụng trên Neon (nhánh `develop`) ngày 01/12. Thay đổi tiếp theo dùng V9.
- `db/dev` chỉ chạy ở dev/test (prod không nạp, `DevDatabaseGuard` chặn profile dev với database không nằm trên máy): V2 nạp catalog mẫu giả lập vào `serving` (link example.com), V3 đổi tên nguồn `nvt` thành Thuận Computer, V4 thêm cột tương thích cho catalog mẫu cũ, V5 dựng bản sao các bảng `public` từ dữ liệu mẫu, V5_1–V5_4 mô phỏng đặc điểm dữ liệu thật (trạng thái danh mục, nhóm cùng model, thông số dạng mã, tin trùng tên của Phong Vũ).
- Hai tài khoản thử (`DemoAccounts`) bật sẵn ở dev/test; prod chỉ tạo khi `DEMO_ACCOUNTS=true` với mật khẩu riêng.
- Test chạy PostgreSQL thật (không dùng H2), xem [README](../README.md). `python3 scripts/check-schema.py` đối chiếu sơ đồ schema với V1 và V6 (bảng `app`: cột, kiểu, NN/NULL, khóa ngoại) và với bản sao catalog `public` của dev/test.
