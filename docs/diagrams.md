# Sơ đồ thiết kế

Bộ sơ đồ mô tả các chức năng đang chạy của Smart Store Web và dữ liệu phía sau. Mỗi loại sơ đồ có một file trong `docs/diagrams/`. Sheet 01 luôn là tổng quan đầy đủ; các sheet sau trình bày chi tiết từng nhóm và dùng lại đúng các đối tượng của tổng quan.

| Sơ đồ | Tổng quan (sheet 01) | Sheet chi tiết | Ảnh xem trước |
| --- | --- | --- | --- |
| [Use case UML](diagrams/use-case-final.drawio) | 29 use case, 4 actor, 46 association, 4 quan hệ «extend» | 02 Khám phá và chức năng dùng chung · 03 Tài khoản và chức năng cá nhân · 04 Quản trị · 05 Nguồn dữ liệu | [PNG](diagrams/previews/use-case-final.png) |
| [ERD Chen](diagrams/erd-chen-final.drawio) | 14 thực thể, 20 quan hệ, 87 thuộc tính thực thể và 8 thuộc tính quan hệ (đủ cột của từng bảng, trừ khóa ngoại) | 02 Catalog và giá · 03 Tài khoản, giỏ và hành vi · 04 Yêu cầu và kết quả đề xuất · 05 Hội thoại và thẻ sản phẩm · 06 Sở thích và yêu thích | [PNG](diagrams/previews/erd-chen-final.png) |
| [Schema quan hệ](diagrams/schema-decimal.drawio) | 19 bảng (7 `public`, 12 `app`), 18 khóa ngoại, 7 mã logic | 02 Catalog đọc từ pipeline · 03 Tài khoản, giỏ và hành vi · 04 Yêu cầu và kết quả đề xuất · 05 Hội thoại và thẻ sản phẩm · 06 Khóa, ràng buộc và phạm vi · 07 Xác thực tài khoản · 08 Sở thích và yêu thích | [PNG](diagrams/previews/schema-decimal.png) |

`python3 scripts/check-schema.py` (chạy trong CI) đối chiếu sơ đồ schema với migration `V1`, `V6`, `V7`, `V8` (cột, kiểu, NN/NULL, khóa ngoại) và bản sao catalog `public` dùng cho dev/test; kiểm tra đủ 7 mã logic trên tổng quan và các sheet nhất quán với tổng quan. Ảnh xem trước là sheet 01 của mỗi file; sau khi sửa sơ đồ, chạy `./scripts/export-diagram-previews.sh` (cần draw.io Desktop) để xuất lại.

Phạm vi kiểm tra tự động: FK của `app` được đọc từ migration; 7 FK catalog được đối chiếu với danh sách khai báo trong script, còn bản sao dev không dựng các FK này. Script không tự kết nối database chung, không xác minh mọi CHECK/UQ hoặc toàn bộ bảng của pipeline. Lần đối chiếu metadata thật ngày 05/12/2026 đã xác nhận các cột và 18 FK được vẽ; xem [báo cáo rà soát](review-2026-12-05.md). Sơ đồ là phần database phục vụ web, không phải toàn bộ schema Gold.

## 1. Phạm vi mô hình

- Website hỗ trợ tìm kiếm, so sánh, đề xuất và chuyển người dùng sang trang nhà bán để mua. Không có đơn hàng, thanh toán hay vận chuyển.
- Catalog (danh mục, sản phẩm, nhóm model, tin đăng, giá, nhà bán, thông số) nằm trong các bảng `public` do pipeline của nhóm dữ liệu ghi; web chỉ đọc. Dữ liệu phát sinh từ website nằm trong schema `app`.
- Mỗi trang nhà bán là một sản phẩm; các sản phẩm cùng model được gom bằng `product_group_key`. Web chỉ so giá các tin đăng cùng nhóm **và cùng cấu hình** (RAM, ổ cứng, CPU).
- Nhà bán là nguồn dữ liệu, không phải actor: không có tài khoản nhà bán, màn hình sửa giá hay bước duyệt giá.
- Sơ đồ chỉ vẽ chức năng đang chạy. Đề xuất hiện chọn bằng bộ lọc, chat trả lời theo kịch bản. Cá nhân hóa bằng AI và gửi sự kiện cho nhóm dữ liệu chưa triển khai nên chưa vẽ; các cột dành sẵn (`personalized`, `score`, `synced_at`) vẫn có trên schema vì database có.

## 2. Use case

### Actor và quyền

| Actor | Phạm vi |
| --- | --- |
| Khách chưa đăng ký | Chức năng công khai: xem, tìm, lọc, sắp xếp, xem chi tiết và bảo hành, so sánh giá và thông số, lịch sử giá, nhà cung cấp, đề xuất, mở trang nhà bán; đăng ký và xác thực tài khoản |
| Người dùng đã đăng ký | Các chức năng công khai; đăng nhập, đăng xuất, đặt lại mật khẩu; sau khi đăng nhập: giỏ, yêu thích, khảo sát sở thích, lịch sử, hồ sơ, chat |
| Quản trị viên | Đăng nhập, đăng xuất, cập nhật hồ sơ, đặt lại mật khẩu; thống kê, quản lý tài khoản và phân quyền, kiểm tra độ mới dữ liệu |
| Hệ thống DE / Pipeline Gold | Công bố catalog và giá vào các bảng `public`; web đọc |

Quyền theo tài khoản đang đăng nhập: phiên ADMIN xem được cửa hàng nhưng không dùng giỏ, yêu thích, chat hay tạo đề xuất (chức năng của tài khoản CUSTOMER).

### Tiền điều kiện

| Use case | Actor | Tiền điều kiện |
| --- | --- | --- |
| Đăng ký tài khoản | Khách chưa đăng ký | Email và số điện thoại chưa thuộc tài khoản nào; không tự chọn vai trò |
| Xác thực email hoặc số điện thoại | Khách chưa đăng ký, Người dùng đã đăng ký | Vừa đăng ký, hoặc đăng nhập đúng mật khẩu nhưng tài khoản chưa xác thực; hoặc xác thực kênh còn lại từ trang cá nhân |
| Đăng nhập | Người dùng đã đăng ký, Quản trị viên | Tài khoản ACTIVE, đã xác thực email hoặc số điện thoại |
| Đặt lại mật khẩu khi quên | Người dùng đã đăng ký, Quản trị viên | Email hoặc số điện thoại đã xác thực, tài khoản ACTIVE |
| Đăng xuất | Người dùng đã đăng ký, Quản trị viên | Có phiên đăng nhập |
| Cập nhật hồ sơ và tùy chọn theo dõi hành vi | Người dùng đã đăng ký, Quản trị viên | Có phiên đăng nhập; đổi email, số điện thoại, mật khẩu cần mật khẩu hiện tại. Với admin, ghi nhận hành vi luôn tắt |
| Giỏ, yêu thích, khảo sát, lịch sử, chat | Người dùng đã đăng ký | Có phiên CUSTOMER; chỉ truy cập dữ liệu của chính tài khoản |
| Thống kê, quản lý tài khoản, kiểm tra dữ liệu | Quản trị viên | Có phiên ADMIN, tài khoản ACTIVE |
| Đọc catalog và giá do pipeline công bố | Hệ thống DE / Pipeline Gold | Pipeline đã ghi các bảng `public` |

### Quan hệ «extend»

`extend` đi từ use case bổ sung tới use case cơ sở (nét đứt, mũi tên mở). Use case cơ sở vẫn hoàn thành khi phần bổ sung không chạy.

| Mở rộng → cơ sở | Điểm mở rộng | Điều kiện |
| --- | --- | --- |
| Lọc sản phẩm → Xem danh sách sản phẩm | Điều chỉnh kết quả | Người dùng chọn bộ lọc |
| Sắp xếp sản phẩm → Xem danh sách sản phẩm | Điều chỉnh kết quả | Người dùng chọn thứ tự |
| Xem thông tin bảo hành theo nhà bán → Xem chi tiết sản phẩm | Thông tin nhanh | Người dùng mở mục Bảo hành |
| Xem thẻ sản phẩm trong câu trả lời → Chat tư vấn sản phẩm | Hiển thị câu trả lời | Câu trả lời có mã sản phẩm hợp lệ |

### Quy ước ký pháp

- Association là đường liền không mũi tên, nối trực tiếp actor với use case. Không có extend/include giữa actor và use case, không có đường actor–actor.
- Mỗi chức năng dùng chung là một ellipse duy nhất trên tổng quan; hai actor khách hàng nối vào từ hai phía.
- Đăng ký, Đăng nhập, Đăng xuất là ba mục tiêu độc lập; thứ tự sử dụng không tạo quan hệ extend. Xác thực tài khoản là use case riêng và là tiền điều kiện của Đăng nhập.
- Ghi nhận hành vi là xử lý có điều kiện bên trong các chức năng, không phải include bắt buộc. Database không phải actor; crawler và Gold thuộc hệ thống bên ngoài.

## 3. ERD Chen

Mỗi thực thể có đủ thuộc tính ứng với các cột của bảng; khóa ngoại thể hiện bằng quan hệ, không lặp thành thuộc tính; khóa thay thế `listing_observation_key` của quan sát giá chỉ có ở schema. Thực thể chính của mỗi sheet chi tiết có cùng bộ thuộc tính với tổng quan. Ký pháp min–max: `(min,max)` cạnh thực thể là số lần mỗi bản thể tham gia quan hệ. Khung đôi là thực thể yếu, thoi đôi là quan hệ định danh, ellipse đôi là thuộc tính đa trị. Không lặp khóa ngoại thành thuộc tính khi quan hệ đã thể hiện.

| Thực thể | Bảng |
| --- | --- |
| DANH MỤC (đệ quy: danh mục con (0,1) – danh mục cha (0,N)) | `public.categories` |
| SẢN PHẨM, thuộc tính đa trị “thông số” | `public.products`, `public.product_specifications` |
| NHÓM MODEL | `public.product_groups` (web dùng `product_group_key`) |
| TIN ĐĂNG (chào bán của một nhà bán) | `public.product_listings` |
| NHÀ BÁN | `public.retailers` |
| QUAN SÁT GIÁ (thực thể yếu qua CÓ LỊCH SỬ; khóa bộ phận `date_key`, `crawl_batch_key`) | `public.product_listing_snapshots` |
| NGƯỜI DÙNG | `app.users` |
| MÃ XÁC THỰC (NGƯỜI DÙNG — NHẬN MÃ, 1–N) | `app.verification_codes` |
| HỒ SƠ SỞ THÍCH (thực thể yếu qua CÓ HỒ SƠ; ba thuộc tính đa trị) | `app.explicit_profiles` (mảng jsonb giữ thứ tự chọn) |
| GIỎ NHU CẦU | `app.carts` |
| SỰ KIỆN | `app.events` |
| YÊU CẦU ĐỀ XUẤT | `app.recommendation_requests` |
| HỘI THOẠI, TIN NHẮN | `app.chat_conversations`, `app.chat_messages` |

Bốn quan hệ N–N có thuộc tính sinh bảng liên kết:

| Quan hệ | Bảng | Khóa chính |
| --- | --- | --- |
| GIỎ NHU CẦU — CHỨA — TIN ĐĂNG | `app.cart_items` | `(cart_id, listing_key)` |
| YÊU CẦU ĐỀ XUẤT — ĐỀ XUẤT — TIN ĐĂNG | `app.recommendation_results` | `(request_id, listing_key)`, UQ `(request_id, position)` |
| TIN NHẮN — NHẮC ĐẾN — SẢN PHẨM | `app.chat_message_products` | `(message_id, product_key)`, UQ `(message_id, position)` |
| NGƯỜI DÙNG — YÊU THÍCH — SẢN PHẨM | `app.favorites` | `(user_id, product_key)` |

Quan hệ 1–N đặt khóa ngoại ở phía N. Một người dùng có tối đa một giỏ (`carts.user_id` NOT NULL UNIQUE). Khách chưa đăng ký không có dòng `users`; `events` và `recommendation_requests` cho phép `user_id` NULL. Bảo hành là một thông số của SẢN PHẨM nên không có thực thể riêng; so sánh thông số chỉ đọc catalog, không lưu dữ liệu.

## 4. Schema quan hệ

Ký hiệu: PK khóa chính, FK khóa ngoại, UQ duy nhất, NN bắt buộc, NULL cho phép thiếu (NULL khác chuỗi rỗng và khác 0). Màu xanh lá là bảng `public` do pipeline ghi; xanh dương là bảng `app` do web ghi. Bảng `public` vẽ các cột web đọc cùng khóa của bảng (`product_groups.product_group_key`; `date_key`, `crawl_batch_key` của quan sát giá); bảng `app` vẽ đủ mọi cột của migration.

- **18 khóa ngoại:** 7 trong catalog `public` (do pipeline quản lý) và 11 trong `app` (8 của `V1`, `verification_codes.user_id` của `V6`, `explicit_profiles.user_id` của `V7`, `favorites.user_id` của `V8`).
- **7 mã logic** (nét đứt, không phải khóa ngoại) từ `app` tới catalog: `cart_items.listing_key`, `events.product_key`, `events.listing_key`, `recommendation_requests.category_key`, `recommendation_results.listing_key`, `chat_message_products.product_key`, `favorites.product_key`. Pipeline cấp lại khóa catalog sau mỗi lần nạp, nên `app` lưu mã dạng chữ và không ràng buộc khóa ngoại.
- **Tiền:** `NUMERIC`, đơn vị VND; `price_snapshot` > 0, `max_budget` ≥ 0. Giá catalog bằng 0 hoặc NULL là chưa có giá.
- **Tình trạng hàng** suy ra từ `stock_status`, `stock_quantity`, `is_pre_order` của quan sát giá; sắp hết hàng vẫn tính là còn hàng.
- **Giới hạn:** số lượng giỏ 1–99; `position`, `sequence_no` > 0; `score` 0–100 khi khác NULL; `payload`, `preferences` là JSON object.
- **Thứ tự:** mỗi tin nhắn có `sequence_no` duy nhất trong hội thoại; chỉ tin ASSISTANT gắn thẻ sản phẩm.

## 5. Đối chiếu use case → dữ liệu

| Use case | Thực thể / bảng | Cách đáp ứng |
| --- | --- | --- |
| Xem danh sách sản phẩm | SẢN PHẨM, TIN ĐĂNG, QUAN SÁT GIÁ, DANH MỤC | Mỗi model cùng cấu hình một thẻ, kèm số nơi bán và giá tốt nhất |
| Tìm kiếm sản phẩm | `products`, `categories`; `events` | Tìm không dấu theo tên, hãng, danh mục; ghi `search` nếu cho phép ghi nhận |
| Lọc sản phẩm | `categories`, `product_listing_snapshots` | Lọc danh mục (gồm danh mục con) và còn hàng; không cần bảng bộ lọc |
| Sắp xếp sản phẩm | `products`, `product_listing_snapshots` | Nổi bật, giá tăng, giá giảm theo giá trên thẻ |
| Xem chi tiết sản phẩm | `products`, `product_specifications`, `product_listings`, snapshot; `events` | Giá tại nhà bán đang xem, bảng giá cùng cấu hình, thông số theo nhóm, mô tả đã lọc quảng cáo |
| Xem thông tin bảo hành theo nhà bán | `product_specifications`, `product_listings`, `retailers` | Thông số bảo hành của từng tin đăng cùng model, nhà bán đang xem đứng đầu |
| So sánh giá cùng cấu hình giữa các nhà cung cấp | NHÓM MODEL, TIN ĐĂNG, `product_specifications` | Mỗi nhà bán một dòng; tách nhóm khi RAM, ổ cứng hoặc CPU khác nhau |
| So sánh thông số nhiều sản phẩm | `products`, `product_specifications`, snapshot | Tối đa 3 sản phẩm cùng danh mục lớn; không lưu database |
| Xem lịch sử giá | QUAN SÁT GIÁ | Các lần ghi nhận giá và tình trạng theo `observed_at` |
| Xem thông tin nhà cung cấp | NHÀ BÁN, TIN ĐĂNG | Số tin đăng và danh sách chào bán của nhà bán |
| Mở trang sản phẩm tại nhà cung cấp | `product_listings.product_url`; `events` | Chuyển hướng tới trang nhà bán; `outbound_click` không phải giao dịch |
| Nhận đề xuất sản phẩm và nhà cung cấp | YÊU CẦU ĐỀ XUẤT, ĐỀ XUẤT | Lưu nhu cầu, bộ lọc, ngân sách, kết quả và giá lúc đề xuất; khách có `user_id` NULL |
| Đăng ký tài khoản | NGƯỜI DÙNG | Tạo CUSTOMER chưa xác thực; email và số điện thoại duy nhất |
| Xác thực email hoặc số điện thoại | NGƯỜI DÙNG, MÃ XÁC THỰC | Mã 6 chữ số, chỉ lưu bản băm; đúng mã thì ghi thời điểm xác thực và tự đăng nhập |
| Đăng nhập | NGƯỜI DÙNG; phiên ứng dụng | Kiểm tra ACTIVE và đã xác thực; phiên không phải thực thể nghiệp vụ |
| Đặt lại mật khẩu khi quên | NGƯỜI DÙNG, MÃ XÁC THỰC | Mã gửi tới kênh đã xác thực; luôn trả cùng một thông báo |
| Đăng xuất | Phiên ứng dụng | Hủy phiên, giữ nguyên dữ liệu |
| Khảo sát sở thích mua sắm | HỒ SƠ SỞ THÍCH | Một hồ sơ mỗi tài khoản; mã danh mục và thương hiệu lấy từ catalog |
| Lưu và xem sản phẩm yêu thích | YÊU THÍCH | Một dòng mỗi (tài khoản, sản phẩm); giá theo catalog hiện tại |
| Quản lý giỏ nhu cầu | GIỎ NHU CẦU, CHỨA | Số lượng nhu cầu 1–99; món không khả dụng được giữ để khách tự xóa |
| Xem lịch sử đã xem và lịch sử đề xuất | SỰ KIỆN, YÊU CẦU ĐỀ XUẤT | Đọc theo tài khoản từ phiên |
| Xem lại và tiếp tục hội thoại | HỘI THOẠI, TIN NHẮN | Chỉ chủ sở hữu; giữ thứ tự tin nhắn |
| Cập nhật hồ sơ và tùy chọn theo dõi hành vi | NGƯỜI DÙNG, MÃ XÁC THỰC | Đổi email/số điện thoại cần mật khẩu hiện tại và mã; đổi mật khẩu cần mật khẩu hiện tại và nhập lại mật khẩu mới |
| Chat tư vấn sản phẩm | HỘI THOẠI, TIN NHẮN | Lưu tin USER/ASSISTANT theo thứ tự |
| Xem thẻ sản phẩm trong câu trả lời | NHẮC ĐẾN | Chỉ tin ASSISTANT; bỏ mã không còn trong catalog |
| Xem thống kê hoạt động website | `users`, `events`, `recommendation_requests`, `products` | Tổng hợp dữ liệu có sẵn; không cần bảng riêng |
| Quản lý tài khoản và phân quyền | `users.role`, `users.status` | Luôn còn ít nhất một admin hoạt động |
| Kiểm tra dữ liệu đã đồng bộ và thời điểm cập nhật giá | `retailers`, `product_listings`, snapshot | Số tin đăng và thời điểm ghi nhận gần nhất theo nhà bán |
| Đọc catalog và giá do pipeline công bố | Các bảng `public` | Pipeline ghi; web chỉ đọc |

## Tham khảo

[OMG UML 2.5.1, chương 18](https://www.omg.org/spec/UML/2.5.1/PDF) · [IBM — Extend relationships](https://www.ibm.com/docs/en/dma?topic=diagrams-extend-relationships) · [IBM — System boundary](https://www.ibm.com/docs/en/dma?topic=diagrams-defining-boundaries-system) · [CMU — ER diagrams](https://www.cs.cmu.edu/~christos/courses/dbms.S13/slides/02ERdiagrams.pdf) · [PostgreSQL — Constraints](https://www.postgresql.org/docs/current/ddl-constraints.html)
