# Database

Web đọc catalog từ các bảng `public` do pipeline của nhóm dữ liệu ghi và chỉ ghi vào schema `app` của mình. Sơ đồ và đối chiếu với chức năng: [diagrams.md](diagrams.md).

## Phạm vi ghi

| Schema | Bên ghi | Nội dung |
| --- | --- | --- |
| `public` | Pipeline | Catalog: danh mục, nhóm model, sản phẩm, thông số, tin đăng, quan sát giá, nhà bán. **Web chỉ đọc.** |
| `app` | Web (Flyway, `db/migration`) | Tài khoản, mã xác thực, giỏ nhu cầu, sự kiện, hội thoại, hồ sơ sở thích, sản phẩm yêu thích |

## Môi trường

| Môi trường | Database | Ghi chú |
| --- | --- | --- |
| Dev, test | PostgreSQL trên máy | Flyway chạy `db/migration` và `db/dev` (catalog mẫu). `DevDatabaseGuard` chặn profile `dev` nếu database không nằm trên máy |
| Chung (`prod`) | Neon, project "IT Advisor", nhánh `develop`, database `web_app`, role `webui_app` | Chỉ chạy `db/migration`. Database `serving-db` trên cùng project thuộc nhóm AI; web không đọc |

Lưu ý với database chung:

- Pipeline ghi thẳng vào các bảng `public` của `web_app` (lần nạp gần nhất 16–17/12/2026). Web nạp lại chỉ mục catalog mỗi 10 phút nên dữ liệu mới tự hiện, không cần deploy lại. Các điểm dữ liệu còn cần nhóm dữ liệu xử lý: [gold-data-requirements.md](gold-data-requirements.md).
- Tách quyền là quy ước trong code: các role tạo trên console Neon đều thuộc `neon_superuser`. `webui_app` được tạo bảng trong `public` nhờ quyền `CREATE` do chủ database cấp.
- Các bảng `public` chép từ Supabase còn bật Row Level Security nhưng không có policy; `webui_app` là chủ bảng nên không bị chặn. Role khác muốn đọc phải có policy.

## Catalog (`public`)

| Bảng | Web dùng để |
| --- | --- |
| `products` | Tên, hãng, mô tả, ảnh, danh mục; `product_group_key` gom cùng model ở các nhà bán. Mỗi trang nhà bán là một sản phẩm |
| `product_listings` | Tin đăng của một nhà bán (một chào bán): URL, ảnh, `retailer_key` |
| `product_listing_snapshots` | Giá, giá gốc, tồn kho theo lần quan sát. Web lấy bản `is_current`, không có thì bản `observed_at` mới nhất |
| `product_specifications` | Thông số (tên tiếng Việt hoặc dạng mã), gồm cả thông tin bảo hành của từng tin đăng |
| `categories` | Hai bộ danh mục cùng tồn tại; web gộp các mục trùng tên tiếng Việt |
| `retailers` | Sáu nhà bán; `is_active` quyết định nhà bán có hiển thị |

Quy ước đọc (gom ở `CatalogRepository`):

- **Giá:** 0 hoặc NULL là chưa có giá, web hiện "Liên hệ nhà bán". Tiền là `NUMERIC`, phía Java `BigDecimal`, đơn vị VND.
- **Tồn kho:** web không dùng (từ 18/12/2026) vì dữ liệu tồn kho các nhà bán không đồng đều: FPT Shop luôn ghi 0 hoặc trống, Thuận Computer và Hoàng Hà không ghi. API vẫn trả `availability` theo dữ liệu gốc nhưng giao diện không hiện và không lọc theo nó. **Mua được** là có giá và nhà bán đang hiển thị, dùng chung cho giá tốt nhất và giỏ.
- **Cấu hình:** tin cùng `product_group_key` nhưng khác RAM, ổ cứng hoặc CPU không so giá và không mượn thông số của nhau.
- **Cờ chất lượng:** `is_active`/`is_current` của sản phẩm và snapshot là cờ chất lượng của bản Gold, không phải trạng thái bán.
- **Khóa:** `product_key`, `listing_key`… do pipeline cấp và đổi sau mỗi lần nạp lại; web không viết cứng khóa nào.
- **Cùng link:** pipeline nạp lại một link thì tạo sản phẩm và tin mới, dòng cũ vẫn còn. Các tin cùng `retailer_key` và cùng link (bỏ khoảng trắng, `#…`, `/` cuối, viết thường; giữ `?…`) là một chào bán: tin có lần chụp giá mới nhất làm giá hiện tại, tin cũ chỉ còn trong lịch sử giá (gộp chung). Chỉ đọc, không sửa dữ liệu.
- **Không còn nơi bán:** sản phẩm không còn tin nào (kể cả khi tin đã bị tin mới cùng link thay) không có trong danh sách, tìm kiếm và số đếm. Mở mã của nó (yêu thích, chat cũ, link đã lưu) thì chuyển sang sản phẩm đang giữ tin mới nhất cùng link; không tìm được thì vẫn mở trang cũ.

## Bảng của web (`app`)

| Bảng | Vai trò và khóa |
| --- | --- |
| `users` | PK UUID `id`; email duy nhất không phân biệt hoa thường; `phone` duy nhất khi có (lưu dạng `0xxxxxxxxx`); mật khẩu băm BCrypt; role CUSTOMER/ADMIN; status ACTIVE/LOCKED; `tracking_opt_out`; `email_verified_at`, `phone_verified_at` |
| `verification_codes` | PK UUID `id`; `user_id` (FK, xóa theo tài khoản); mục đích VERIFY_EMAIL/VERIFY_PHONE/RESET_PASSWORD/CHANGE_EMAIL/CHANGE_PHONE; kênh EMAIL/SMS; `target`; bản băm của mã 6 chữ số; số lần nhập sai; `expires_at`; `used_at` |
| `carts` | PK UUID `id`; `user_id` duy nhất: tối đa một giỏ mỗi tài khoản, không có giỏ ẩn danh |
| `cart_items` | PK `(cart_id, listing_key)`; số lượng nhu cầu 1–99; thời điểm thêm |
| `events` | PK UUID `id` giữ nguyên khi gửi lại; user tùy chọn; `product_key`/`listing_key`; session; loại sự kiện; payload; thời điểm phát sinh/nhận/đồng bộ |
| `chat_conversations` | PK UUID `id`; `user_id`, tiêu đề, thời điểm tạo/cập nhật; phiên AI `ai_session_id`, `ai_session_token`, `ai_version` (V13: cả ba cùng NULL khi chưa hỏi AI; token chỉ dùng phía server, không có API nào trả ra) |
| `chat_messages` | PK UUID `id`; `sequence_no` (UQ theo hội thoại), sender USER/ASSISTANT, nội dung, model, `details` jsonb (phần đi kèm câu trả lời AI, V9) |
| `explicit_profiles` | PK `user_id` (FK, xóa theo tài khoản): tối đa một hồ sơ sở thích mỗi tài khoản. `domains` 1–2 mã (mục đầu là chính), `preferred_brands` ≤ 3, `preferred_categories` ≤ 4 là mảng jsonb giữ thứ tự chọn; `budget_band` một trong 7 khoảng hoặc NULL; `profile_version` tăng mỗi lần lưu |
| `favorites` | PK `(user_id, product_key)` (user_id FK, xóa theo tài khoản); thời điểm lưu; tối đa 500 mục mỗi tài khoản (kiểm tra ở service, không phải ràng buộc database) |

Mã catalog trong `app` (`listing_key`, `product_key`, `category_key`) là mã logic dạng chữ, không có khóa ngoại sang `public`. Mục trỏ tới tin đăng hoặc sản phẩm đã rời catalog vẫn được giữ (giỏ, yêu thích) để người dùng tự xử lý.

**Khóa catalog phải ổn định.** Lưu mã dưới dạng chữ và bỏ FK chỉ cho phép giữ dòng khi catalog mất mục; không bảo vệ khỏi việc pipeline tái sử dụng cùng một số cho sản phẩm khác. Khi đó giỏ, yêu thích và lịch sử có thể trỏ nhầm mà phép JOIN vẫn thành công. Pipeline cần giữ khóa theo định danh nguồn hoặc cung cấp ánh xạ chuyển khóa trước khi nạp lại; web hiện chưa có cơ chế phát hiện việc tái sử dụng khóa.

Các thao tác thêm/bỏ yêu thích khóa dòng tài khoản trong cùng transaction với kiểm tra giới hạn và ghi dữ liệu. Gửi/xác nhận mã cũng khóa dòng tài khoản để hai request không cùng vượt giới hạn gửi, số lần thử hoặc sử dụng lại mã; lỗi nhập mã vẫn commit số lần thử đã tăng.

Chỉ mục: unique `lower(users.email)`, unique `users(phone) WHERE phone IS NOT NULL`, `verification_codes(user_id, purpose, created_at)`, chỉ mục cho các cột tham chiếu không đứng đầu PK/UQ, `events(user_id, occurred_at)`, `events(session_key, occurred_at)` và partial index `events(received_at) WHERE synced_at IS NULL`.

## Quyết định dữ liệu

- **Tiền** dùng `NUMERIC` (Java `BigDecimal`); không dùng FLOAT/DOUBLE. NULL là chưa biết, không thay bằng 0.
- **Đề xuất đã gỡ (13/12/2026).** Trang Đề xuất AI thay bằng trang Trợ lý AI; `V10` xóa hai bảng `recommendation_requests`, `recommendation_results` (cả dữ liệu cũ) và sự kiện `recommendation_view`.
- **Sự kiện lưu bền vững** cho lịch sử hoạt động; `synced_at` đánh dấu đã gửi cho nhóm dữ liệu, không có nghĩa phải xóa. Click sang nhà bán không phải đơn hàng.
- **Mã xác thực không lưu dạng đọc được:** chỉ lưu bản băm, hết hạn 10 phút, tối đa 5 lần nhập sai, chờ 60 giây mới gửi lại, tối đa 5 mã mỗi giờ cho mỗi mục đích.
- **Phiên đăng nhập** là hạ tầng ứng dụng (Spring Security, trong bộ nhớ, 30 phút), không có bảng session.

## Migration

| Migration | Nội dung |
| --- | --- |
| `V1__init_schema.sql` | Schema `app` ban đầu và schema `serving` của thiết kế cũ (đã xóa ở V11) |
| `V6__account_verification.sql` | Số điện thoại, thời điểm xác thực, bảng `verification_codes`; tài khoản có sẵn được coi là đã xác thực email |
| `V7__explicit_profiles.sql` | Bảng `explicit_profiles` |
| `V8__favorites.sql` | Bảng `favorites` |
| `V9__chat_message_details.sql` | Cột `chat_messages.details` (jsonb, NULL được): các bước và sản phẩm AI gợi ý kèm mã sản phẩm của web (tin lưu trước 24/12/2026 còn mã tin đăng, nay bỏ qua) |
| `V10__drop_recommendations.sql` | Xóa `recommendation_results`, `recommendation_requests` và sự kiện `recommendation_view`; ràng buộc `event_type` không còn nhận loại này |
| `V11__drop_serving_schema.sql` | Xóa schema `serving` (6 bảng trống của thiết kế catalog cũ, web đọc `public` từ 13/11) |
| `V12__drop_chat_message_products.sql` | Xóa `chat_message_products` (thẻ sản phẩm chat kiểu cũ của V1): sản phẩm trợ lý gợi ý chỉ lưu trong `chat_messages.details` |
| `V13__chat_ai_session.sql` | Ba cột phiên AI trong `chat_conversations` (mã phiên, token, version AI trả về lần cuối): khởi động lại server vẫn chat tiếp với AI trong hội thoại cũ |

- Không sửa migration đã áp dụng; thay đổi tiếp theo dùng **V14**. Các số V2–V5_4 đã dùng cho dữ liệu mẫu trong `db/dev`.
- `db/dev` chỉ chạy ở dev/test: V2 nạp catalog mẫu vào schema `serving` tạm (V11 xóa sau khi đã chép), V3 đổi tên nguồn `nvt` thành Thuận Computer, V4 thêm cột tương thích, V5 dựng bản sao các bảng `public`, V5_1–V5_4 mô phỏng đặc điểm dữ liệu thật (trạng thái danh mục, nhóm cùng model, thông số dạng mã, tin trùng tên).
- Hai tài khoản thử (`DemoAccounts`) bật sẵn ở dev/test; ở `prod` chỉ tạo khi `DEMO_ACCOUNTS=true` với mật khẩu riêng.
