# Tổng kết công việc và chức năng Smart Store Web

Cập nhật ngày **01/12/2026** theo code, cấu hình, SQL, tài liệu trong repository và dữ liệu thật trên database dùng chung (Neon, database `web_app`; trước 24/11 là Supabase).

Smart Store Web là website hỗ trợ tìm kiếm sản phẩm công nghệ, so sánh giá cùng cấu hình giữa các nhà cung cấp, nhận đề xuất và chuyển sang trang nhà cung cấp để mua. Web đã chạy trên **catalog thật do pipeline của nhóm dữ liệu ghi** (26.299 sản phẩm từ 6 nhà bán; ghi vào Supabase, chép nguyên sang Neon ngày 24/11). Tích hợp AI thật, cá nhân hóa và gửi sự kiện cho nhóm dữ liệu chưa hoàn thành.

Tài liệu gồm hai phần: **những công việc đã thực hiện**, sau đó là **chức năng và trạng thái của project**. Đây là tổng kết trạng thái hiện tại, không phải nhật ký commit hoặc xác nhận hệ thống đã sẵn sàng triển khai công khai.

## 1. Những công việc đã thực hiện

### 1.1. Thống nhất phạm vi và quy tắc nghiệp vụ

- Website dừng ở tìm kiếm, so sánh, đề xuất và chuyển người dùng sang nhà cung cấp; không xử lý đơn hàng, thanh toán, vận chuyển.
- Không có tài khoản nhà bán, nhà bán tự sửa giá hay Admin duyệt giá. Nhà cung cấp là dữ liệu nguồn, không phải vai trò đăng nhập.
- Tài khoản chỉ có CUSTOMER và ADMIN. Khách chưa đăng nhập dùng được các chức năng công khai; dữ liệu cá nhân cần phiên đăng nhập.
- Catalog do pipeline ghi, web chỉ đọc. Theo cách pipeline tạo dữ liệu, mỗi trang nhà bán là một sản phẩm; web so sánh giá các sản phẩm cùng model (`product_group_key`) **và cùng cấu hình** (RAM, ổ cứng, CPU).
- Giỏ nhu cầu, hoạt động, lịch sử đề xuất và hội thoại lưu trong database. Đăng xuất không xóa các dữ liệu này.
- Tiền dùng `NUMERIC`/`BigDecimal`, đơn vị VND; giá 0 hoặc NULL là chưa có giá. Tình trạng hàng suy ra từ dữ liệu crawl (còn hàng, sắp hết hàng, hết hàng, đặt trước, chưa rõ); sắp hết hàng vẫn tính là còn hàng. Số lượng trong giỏ là nhu cầu, không giữ hàng.

### 1.2. Bộ sơ đồ

Mỗi loại giữ một file chính; sheet đầu là tổng quan đầy đủ, các sheet sau trình bày từng nhóm. Ngày 23/11, ERD và schema được vẽ lại theo catalog thật của pipeline. Từ 25/11, sơ đồ chỉ vẽ chức năng đang chạy (bỏ actor AI, cá nhân hóa và gửi sự kiện cho nhóm dữ liệu).

| Sơ đồ | Nội dung hiện có | File |
| --- | --- | --- |
| Use case UML | 28 use case, 4 actor, 42 association trực tiếp và 3 extend trên sheet tổng quan; 5 sheet | [use-case-final.drawio](diagrams/use-case-final.drawio) |
| ERD Chen | 14 thực thể, 20 quan hệ (catalog: danh mục, sản phẩm, nhóm model, tin đăng, nhà bán, quan sát giá; tài khoản có mã xác thực, hồ sơ sở thích; người dùng yêu thích sản phẩm); 6 sheet | [erd-chen-final.drawio](diagrams/erd-chen-final.drawio) |
| Schema quan hệ | 19 bảng (7 catalog `public` web đọc, 12 `app` web ghi), 18 khóa ngoại và 7 mã logic (nét đứt); 8 sheet | [schema-decimal.drawio](diagrams/schema-decimal.drawio) |

`scripts/check-schema.py` đối chiếu sơ đồ schema với migration V1, V6 và bản sao catalog dùng cho dev/test; chạy trong CI. Thay đổi so với thiết kế 04/11 và lý do được ghi trong [diagram-review.md](diagram-review.md).

### 1.3. Database và dữ liệu

| Schema | Các bảng | Trách nhiệm |
| --- | --- | --- |
| `public` | categories, product_groups, products, product_specifications, product_listings, product_listing_snapshots, retailers | Catalog thật do pipeline ghi; web chỉ đọc |
| `app` | users, verification_codes, carts, cart_items, events, recommendation_requests, recommendation_results, chat_conversations, chat_messages, chat_message_products | Dữ liệu phát sinh từ website, tạo bằng Flyway (V1; V6 thêm số điện thoại, xác thực và mã xác thực) |

Bảng `app` có khóa chính/khóa ngoại, ràng buộc duy nhất, kiểm tra giá, số lượng giỏ, role/status, kiểu JSON object và các chỉ mục phục vụ truy vấn. Mã catalog trong `app` (`listing_key`, `product_key`, `category_key`) là mã logic dạng chữ, không có khóa ngoại, vì pipeline cấp lại khóa sau mỗi lần nạp. Schema `serving` của thiết kế cũ vẫn do V1 tạo nhưng trống và không dùng.

Dữ liệu thật ngày 24/11: 26.299 sản phẩm = 26.299 tin đăng, 6 nhà bán, 73 danh mục sau khi gộp; giá mới nhất ghi nhận 01/11 (FPT Shop 20/10). Database `web_app` trên Neon khoảng 231 MB (trên Supabase khoảng 476 MB, gồm cả schema hệ thống của Supabase), schema `app` khoảng 1,1 MB.

**Chuyển database sang Neon (24/11).** Cả nhóm chuyển từ Supabase sang Neon (project "IT Advisor", nhánh `develop`), mỗi nhóm một database: web dùng `web_app` với role `webui_app`, nhóm AI dùng `serving-db` (pipeline Gold đồng bộ bảng `catalog_*`). `scripts/copy-database.sh` chép `public`, `app` và `serving` từ Supabase (chỉ đọc nguồn) rồi đối chiếu: 29 bảng, số dòng, index, ràng buộc và giá trị sequence khớp; lịch sử Flyway đi cùng nên web không chạy lại V1. Pipeline Gold hiện ghi vào `serving-db`, chưa ghi vào `web_app`, nên catalog của web đứng ở bản chép ngày 24/11 cho tới khi nhóm chốt cách cập nhật.

Dev/test dùng PostgreSQL trên máy với catalog mẫu (`db/dev`): bản sao các bảng `public` cùng cấu trúc catalog thật và dữ liệu mô phỏng các đặc điểm thật (trạng thái danh mục, nhóm cùng model, thông số dạng mã, tin trùng tên). Profile dev tự dừng nếu trỏ tới database không nằm trên máy, để dữ liệu mẫu không lọt vào database dùng chung.

### 1.4. Backend

Java 21, Spring Boot 3.5, Spring MVC, Spring Security, JDBC, Flyway, PostgreSQL (Neon; trước 24/11 là Supabase). Mỗi chức năng chia `controller → service → repository` (`dto`, `provider` cho nguồn bên ngoài: AI, gửi email/SMS); `ArchitectureTest` kiểm tra tự động: chỉ repository viết SQL, controller không gọi repository, service không đọc HTTP request, các chức năng gọi service của nhau chứ không dùng repository của chức năng khác.

| Nhóm code | Công việc đã thực hiện |
| --- | --- |
| `product` | Chỉ mục catalog trong bộ nhớ (nạp khi khởi động, làm mới 10 phút): tìm kiếm không dấu, lọc, sắp xếp, phân trang, đếm theo model. Đọc database chỉ cho trang đang xem. Gom model, chỉ so giá các tin cùng cấu hình (`ProductConfig` đọc RAM/ổ cứng/CPU), tách nhóm gom nhầm theo mã máy (`ModelCodes`), sắp giá theo giá trên thẻ, làm sạch thông số/mô tả/ảnh (`ProductContent`, `SpecLabels`), lịch sử giá, chuyển trang nguồn |
| `cart` | Đọc giỏ, đặt số lượng, xóa món; kiểm tra người sở hữu và chào bán khả dụng; giữ món không khả dụng (hết hàng, tin đã rời catalog) ở cuối giỏ, không tính vào tổng |
| `recommendation` | Lọc ứng viên trên chỉ mục (còn hàng gồm sắp hết, danh mục, ngân sách, hãng, RAM/ổ cứng theo cấu hình đã đọc), kiểm tra lại giá trên database theo lô 50; lưu đầu vào, kết quả, giá lúc đề xuất |
| `chatbot` | Lưu hội thoại/tin nhắn/thẻ sản phẩm, kiểm tra chủ sở hữu, giữ thứ tự; gọi trợ lý ngoài transaction |
| `tracking` | Nhận batch sự kiện, kiểm tra dữ liệu, gắn user/session phía server, chống trùng UUID, đọc lịch sử |
| `user` | Đăng ký bằng email và số điện thoại, xác thực email hoặc số điện thoại bằng mã (`VerificationService`, gửi qua `CodeSender`), quên mật khẩu, hồ sơ, đổi email/số điện thoại/mật khẩu (cần mật khẩu hiện tại), tài khoản đang đăng nhập, đổi quyền tài khoản (luôn còn ít nhất một admin) |
| `admin` | Thống kê cơ bản, quản lý role/status qua chức năng user, độ mới dữ liệu theo nhà bán |
| `config` | Bảo mật phiên, CSRF, BCrypt, tài khoản thử cố định, chặn profile dev với database dùng chung |
| `common` | Lỗi API dùng chung, định dạng, tên hiển thị tiếng Việt cho mã danh mục/nhà bán |
| `home` | Render các trang Thymeleaf |

`RecommendationProvider` và `ChatProvider` là điểm thay dịch vụ mẫu bằng AI thật khi có hợp đồng tích hợp; `CodeSender` là điểm nối dịch vụ gửi email/SMS thật.

### 1.5. Xác thực, phân quyền và kiểm tra dữ liệu

- Mật khẩu băm BCrypt; tự đăng ký luôn tạo CUSTOMER. Đăng nhập bằng email hoặc số điện thoại, dùng session; thao tác ghi cần CSRF. Đổi email/số điện thoại/mật khẩu phải nhập mật khẩu hiện tại; email/số mới không trùng tài khoản khác; hai tài khoản thử không đổi được email.
- Xác thực tài khoản (25/11, migration V6): đăng ký cần cả email và số điện thoại; người dùng chọn nhận mã qua email hoặc SMS, nhập đúng mã của một trong hai là được đăng nhập ngay, kênh còn lại xác thực sau ở trang cá nhân. Mã 6 chữ số chỉ lưu bản băm, hết hạn 10 phút, sai tối đa 5 lần, gửi lại sau 60 giây, tối đa 5 mã/giờ. Quên mật khẩu gửi mã tới email/số đã xác thực và luôn trả cùng một câu. Tài khoản có trước V6 và hai tài khoản thử coi như đã xác thực email. **Email và SMS chưa gửi thật**: mã ghi vào log và hiện trên trang khi bật `VERIFICATION_REVEAL_CODE` (mặc định bật ở dev/local/test, tắt ở prod).
- Kiểm tra quyền sở hữu với giỏ, lịch sử đề xuất và hội thoại; user ID lấy từ phiên xác thực. Trạng thái/quyền tài khoản đọc lại mỗi request để khóa có hiệu lực ngay.
- Không cho Admin tự khóa/hạ quyền mình; luôn còn ít nhất một Admin hoạt động.
- Kiểm tra kích thước/kiểu đầu vào, loại sự kiện, giới hạn batch (phần tử null trả 400), số lượng giỏ; giá trị RAM/ổ cứng sai định dạng trả 400.
- Hai tài khoản thử cố định (`admin@example.test`, `customer@example.test`); với database dùng chung phải đặt mật khẩu riêng trong `.env`, web từ chối mật khẩu mẫu công khai.
- Đường dẫn không tồn tại trả trang 404 tiếng Việt; tài nguyên tĩnh không truy vấn database.
- Pool kết nối tối đa 5/máy và không giữ kết nối rảnh (`minimum-idle: 0`), để Neon tự tắt máy chủ khi không dùng (trên Supabase giới hạn 3/máy vì gói Nano chỉ cho 15 kết nối cho cả nhóm).

### 1.6. Giao diện

Các trang catalog, chi tiết, so sánh, nhà cung cấp, tài khoản, giỏ, đề xuất, hội thoại và Admin đã nối database/API. JavaScript chính: `api.js`, `account.js`, `cart.js`, `tracking.js`, `recommendation.js`, `chatbot.js`, `admin.js`, `main.js`.

- Mỗi model cùng cấu hình một thẻ, ghi số nơi bán và giá tốt nhất; ảnh thẻ của CellphoneS dùng bản thu nhỏ của CDN (khoảng 20 KB thay vì ảnh gốc tới 735 KB).
- Trang chi tiết: khung giá của chính nhà bán đang xem kèm gợi ý “Rẻ hơn tại …”, bảng giá mỗi nhà bán một dòng (giá, tình trạng, thời điểm ghi nhận, thêm giỏ, trang nhà bán, lịch sử giá), thông số, mục “Thông tin thêm”, sản phẩm liên quan ưu tiên còn hàng và giá gần.
- Bố cục điện thoại: bảng giá cuộn ngang, không tràn trang; ảnh hỏng được ẩn.
- CSS đã dọn các style của giao diện cũ không còn dùng.

### 1.7. Kết nối dữ liệu thật và xử lý chất lượng dữ liệu

Khi chuyển sang catalog thật, web xử lý các đặc điểm của dữ liệu pipeline ngay khi hiển thị, đồng thời báo lại cho nhóm dữ liệu ([gold-data-requirements.md](gold-data-requirements.md)):

| Đặc điểm dữ liệu | Cách web xử lý |
| --- | --- |
| Hai bộ danh mục cùng tồn tại, nhiều mục trùng tên tiếng Việt | Gộp mục cùng tên; đếm theo model |
| `is_active`/`is_current` là cờ chất lượng, không phải trạng thái bán | Không lọc theo cờ; lấy snapshot hiện hành, nếu không có thì snapshot mới nhất |
| Nhóm model gom nhầm nhiều cấu hình | Tách theo cấu hình (RAM/ổ cứng/CPU khác nhau) và theo mã máy đầy đủ trong tên |
| Phong Vũ đăng một máy thành nhiều tin trùng tên (máy trưng bày) | Gộp thành một sản phẩm; bảng giá mỗi nhà bán một dòng (bớt 872 thẻ trùng) |
| CellphoneS ghi thông số bằng mã, Phong Vũ thiếu thông số | Dịch mã theo danh sách cho phép; mượn thông số của tin cùng model, ghi rõ nguồn |
| Mô tả là banner khuyến mãi hết hạn, câu SEO, giá cũ | Mục “Thông tin thêm” bỏ từng câu quảng cáo, ghi nhà bán đã đăng |
| Ảnh FPT Shop là logo/banner của trang | Bỏ ảnh dùng chung cho từ 20 sản phẩm khác tên; mượn ảnh tin cùng model |
| Khóa đổi sau mỗi lần nạp lại | Không viết cứng khóa; giỏ giữ tin đã rời catalog ở mục không khả dụng để khách tự xóa |

Đo trên dữ liệu thật: nạp chỉ mục khoảng 12 giây khi khởi động; thời gian phản hồi trung vị 144 ms trên 695 lượt gọi trang/API.

### 1.8. Ghi nhận hành vi và lưu lịch sử

Bảy loại sự kiện: `page_view`, `product_view`, `search`, `add_to_cart`, `recommendation_view`, `chatbot_open`, `outbound_click`. Browser gửi batch; backend lưu `app.events`, lấy user/session phía server và chống trùng theo UUID khi gửi lại. Có tùy chọn tạm dừng ghi nhận hành vi; giỏ, chat và yêu cầu đề xuất vẫn được lưu để phục vụ chức năng.

Worker gửi sự kiện cho nhóm dữ liệu chưa triển khai; `synced_at` vẫn NULL. Chi tiết trong [tracking-events.md](tracking-events.md).

### 1.9. Dọn project và tài liệu

Đã bỏ các phần được thay thế: catalog trong bộ nhớ cũ, đọc schema `serving`, API biến thể, CSS và hàm không còn dùng; gom quy tắc chọn “giá tốt nhất” về một chỗ dùng chung cho thẻ, trang chi tiết, bảng so sánh và đề xuất.

| Tài liệu | Nội dung |
| --- | --- |
| [README](../README.md) | Tổng quan, chạy local/database dùng chung (Neon), chép dữ liệu, cấu hình và kiểm thử |
| [architecture.md](architecture.md) | Kiến trúc, trách nhiệm module, cách đọc catalog thật |
| [database.md](database.md) | Phạm vi ghi, catalog `public`, bảng `app`, quy ước và migration |
| [api-contracts.md](api-contracts.md) | Endpoint, quyền, request/response và giới hạn |
| [tracking-events.md](tracking-events.md) | Loại sự kiện, ingest, retry, opt-out và lưu lịch sử |
| [gold-data-requirements.md](gold-data-requirements.md) | Yêu cầu dữ liệu và các điểm còn mở với nhóm dữ liệu/AI |
| [diagram-data-mapping.md](diagram-data-mapping.md) | Đối chiếu 28 use case với dữ liệu và trạng thái code |
| [diagram-review.md](diagram-review.md) | Quyết định thiết kế, ký pháp, thay đổi sơ đồ |

### 1.10. Kiểm thử và kiểm tra

| Kiểm tra | Kết quả |
| --- | --- |
| Java (PostgreSQL thật, không H2) | 123 kiểm thử đạt (01/12; thêm yêu thích theo tài khoản, giới hạn 500, mục rời catalog; so sánh thông số tối đa 3 sản phẩm; khảo sát sở thích: bắt buộc một lần, sửa được, kiểm tra mã theo catalog, chỉ khách hàng, API nội bộ cần token): giao diện, API, bảo mật, giỏ, tracking, đề xuất, chat, Admin, dữ liệu mô phỏng catalog thật, chặn profile dev trỏ database ngoài máy, luật kiến trúc; có kiểm thử theo quy tắc nghiệp vụ: cùng model khác RAM không so giá, sắp giá theo giá trên thẻ, sắp hết hàng là còn hàng, catalog vẫn nạp khi nhà bán bị tắt, giỏ giữ món không khả dụng, đổi email/mật khẩu, xác thực (định dạng và trùng số, chưa xác thực không đăng nhập được, chỉ cần một trong hai kênh, sai 5 lần, mã hết hạn, tự đăng nhập, xác thực nốt ở hồ sơ), quên mật khẩu qua email và số điện thoại, đổi số điện thoại |
| JavaScript | 94 kiểm thử đạt (01/12; thêm nút ♡ và trang Yêu thích, thanh so sánh tối đa 3 và chỉ cùng danh mục lớn, hộp tìm thêm sản phẩm, trang so sánh lọc dòng và nhóm khác nhau, chọn thẻ khảo sát, lĩnh vực chính/phụ, giới hạn số lựa chọn, chuyển tới /onboarding khi chưa làm): thêm giỏ gửi lần lượt khi phản hồi lệch thứ tự, mục không khả dụng, chat bấm “Mới” khi đang tải, biểu đồ giá, trang đổi email/số điện thoại/mật khẩu riêng, nút hiện/ẩn mật khẩu, đăng ký có số điện thoại, trang xác thực chọn email hoặc SMS, xác thực nốt ở hồ sơ, quên mật khẩu, giá nhiều số lẻ; ESLint và Prettier sạch |
| Schema draw.io | Khớp V1, V6, V7, V8 và bản sao catalog; 18 khóa ngoại và đủ 7 mã logic trên tổng quan; ngày 28/11 đối chiếu Neon: 110/110 cột khớp (71 cột `app`, 39 cột catalog vẽ trên sơ đồ; V7, V8 áp dụng trên Neon ngày 01/12 sau lần đối chiếu này) |
| Chuyển sang Neon (24/11) | 29 bảng khớp Supabase (số dòng, index, ràng buộc, sequence); trên `web_app`: Flyway không chạy lại V1, các trang catalog, đăng nhập khách/admin, thêm/xóa giỏ, thống kê, độ mới nguồn chạy đúng |
| Dữ liệu thật (23/11, Supabase) | 695 lượt gọi trang/API không lỗi; đi 31 bước như khách hàng và admin trên Chrome không có lỗi JavaScript, ảnh hỏng hay tràn ngang; so ảnh chụp trước/sau khi dọn CSS |

`scripts/test-backend.sh` chạy đủ các bước trên máy với PostgreSQL tạm; GitHub Actions chạy cùng bộ kiểm thử mỗi lần push. Chưa có kiểm thử tải, tích hợp AI hoặc vận hành production.

## 2. Chức năng của project

### 2.1. Nhóm người dùng và hệ thống tham gia

| Đối tượng | Quyền hoặc vai trò |
| --- | --- |
| Khách chưa đăng nhập | Xem và tìm sản phẩm, lọc/sắp xếp, so sánh giá và so sánh thông số tối đa 3 sản phẩm, xem lịch sử giá/nhà cung cấp, nhận đề xuất chung, mở link nguồn, đăng ký (email và số điện thoại) rồi xác thực một trong hai bằng mã, đặt lại mật khẩu khi quên |
| Người dùng đã đăng nhập | Dùng chức năng công khai; làm khảo sát sở thích một lần và sửa lại, thêm giỏ, lưu sản phẩm yêu thích, xem lịch sử của mình, cập nhật hồ sơ, đổi email/số điện thoại/mật khẩu, dùng chat và tiếp tục hội thoại |
| Admin | Quản lý quyền/trạng thái tài khoản, xem thống kê và độ mới dữ liệu theo nhà bán; xem catalog, đổi email/mật khẩu; không sửa giá hoặc catalog, không dùng giỏ/chat/tạo đề xuất |
| DE / Pipeline Gold | Công bố catalog/giá vào database dùng chung, web đọc (đã chạy trên Supabase; trên Neon hiện ghi vào `serving-db` của AI) |

### 2.2. Danh sách 28 use case và trạng thái

“Đã có” nghĩa là chức năng chạy trên catalog thật. Chi tiết dữ liệu từng chức năng ở [diagram-data-mapping.md](diagram-data-mapping.md). Cá nhân hóa đề xuất và gửi sự kiện hành vi cho nhóm dữ liệu chưa làm nên đã bỏ khỏi sơ đồ ngày 25/11 (để tính sau).

| STT | Chức năng | Hành vi và trạng thái hiện tại |
| --- | --- | --- |
| 1 | Xem danh sách sản phẩm | Đã có; mỗi model cùng cấu hình một thẻ, 24 thẻ/trang |
| 2 | Tìm kiếm sản phẩm | Đã có tìm kiếm không dấu theo tên/hãng/danh mục |
| 3 | Lọc sản phẩm | Lọc danh mục (gồm danh mục con) và còn hàng (gồm sắp hết hàng); ngân sách và cấu hình ở chức năng đề xuất |
| 4 | Sắp xếp sản phẩm | Nổi bật (nhiều nơi bán, còn hàng, có ảnh, mới cập nhật), giá tăng, giá giảm theo đúng giá trên thẻ |
| 5 | Xem chi tiết sản phẩm | Giá tại nhà bán đang xem, bảng giá cùng cấu hình, thông số, thông tin thêm, sản phẩm liên quan |
| 6 | So sánh giá cùng cấu hình | Trang chi tiết và trang so sánh (model bán ở từ hai nhà bán), mỗi nhà bán một dòng; tách nhóm khi RAM/ổ cứng/CPU khác nhau |
| 7 | Xem lịch sử giá | Biểu đồ giá theo thời gian và bảng mốc giá/tình trạng theo tin đăng |
| 8 | Xem thông tin nhà cung cấp | 6 nhà bán, số tin đăng, danh sách chào bán có phân trang |
| 9 | Nhận đề xuất sản phẩm và nhà cung cấp | Bộ lọc theo danh mục/ngân sách/hãng/RAM/ổ cứng, tối đa 10 kết quả; chưa diễn giải nhu cầu tự nhập |
| 10 | Mở trang sản phẩm tại nhà cung cấp | Redirect tới URL thật của nhà bán |
| 11 | Đăng ký tài khoản | Tạo CUSTOMER với email và số điện thoại (đều bắt buộc, duy nhất), mật khẩu băm; chuyển sang bước xác thực |
| 12 | Đăng nhập | Bằng email hoặc số điện thoại; tài khoản ACTIVE và đã xác thực mới tạo phiên, chưa xác thực thì chuyển sang trang xác thực |
| 13 | Đăng xuất | Hủy phiên, giữ giỏ và lịch sử |
| 14 | Quản lý giỏ nhu cầu | Thêm/sửa số lượng 1–99/xóa; món không khả dụng (hết hàng, tin đã rời catalog) nằm riêng cuối giỏ, không tính vào tổng; không giữ hàng, không tạo đơn |
| 15 | Xem lịch sử đã xem và đề xuất | Trang cá nhân hiện hoạt động gần nhất và 100 yêu cầu đề xuất gần nhất |
| 16 | Xem lại và tiếp tục hội thoại | Có lịch sử theo tài khoản và tiếp tục hội thoại |
| 17 | Cập nhật hồ sơ và tùy chọn tracking | Họ tên, tạm dừng ghi nhận. Trang cá nhân chỉ hiện email, số điện thoại (kèm trạng thái xác thực) và mật khẩu với nút “Đổi”/“Xác thực”; mỗi việc mở một trang riêng (cần mật khẩu hiện tại; email/số mới nhập đúng mã mới được lưu). Ô mật khẩu có nút con mắt để xem lại đã nhập gì |
| 18 | Chat tư vấn sản phẩm | Trả lời theo kịch bản, gợi ý sản phẩm thật; chưa dùng AI |
| 19 | Xem thẻ sản phẩm trong câu trả lời | Tối đa 3 thẻ từ kịch bản mẫu |
| 20 | Xem thống kê hoạt động website | 5 số đếm cơ bản; chưa có báo cáo phân tích sâu |
| 21 | Quản lý tài khoản và phân quyền | Đổi CUSTOMER/ADMIN và ACTIVE/LOCKED; 200 tài khoản mới nhất |
| 22 | Kiểm tra dữ liệu và thời điểm cập nhật giá | Số tin đăng, lần ghi nhận giá và lần pipeline thấy tin gần nhất theo nhà bán; chưa có cảnh báo dữ liệu cũ |
| 23 | Đọc catalog và giá do pipeline công bố | Web đọc trực tiếp các bảng `public`; trên Neon catalog là bản chép 24/11 (cách cập nhật do Minh Khôi quyết) |
| 24 | Xác thực email hoặc số điện thoại | Người dùng chọn nhận mã 6 chữ số qua email hoặc SMS; hết hạn 10 phút, sai tối đa 5 lần, gửi lại sau 60 giây; đúng mã là tự đăng nhập. Kênh còn lại xác thực ở trang cá nhân. Email/SMS chưa gửi thật: mã ghi log và hiện trên trang khi bật `VERIFICATION_REVEAL_CODE` |
| 25 | Đặt lại mật khẩu khi quên | Nhập email hoặc số điện thoại đã xác thực, nhận mã, đặt mật khẩu mới (8–72 ký tự, nhập lại khớp); luôn trả cùng một câu để không lộ tài khoản |
| 26 | So sánh thông số nhiều sản phẩm | Như các web bán đồ điện tử: chỉ sản phẩm cùng danh mục lớn (không bắt buộc cùng loại), tối đa 3; thanh so sánh cuối màn hình có ô "+ Thêm sản phẩm" tìm ngay trong cùng danh mục; trang `/compare` ("So sánh A vs B") bày giá, tình trạng, RAM/ổ cứng đọc được và thông số nhà bán theo nhóm, giữ hàng tên sản phẩm khi cuộn, tô dòng khác nhau, "Chỉ xem điểm khác biệt"; không cần đăng nhập, không lưu database |
| 27 | Lưu và xem sản phẩm yêu thích | Nút ♡ trên thẻ và trang chi tiết, số trên header; trang `/favorites` sắp xếp theo mới lưu/giá/tên, bỏ thích; lưu theo tài khoản, tối đa 500, mục rời catalog vẫn giữ để tự bỏ |
| 28 | Khảo sát sở thích mua sắm | 4 câu chọn thẻ (lĩnh vực 1–2, danh mục ≤ 4, thương hiệu ≤ 3, ngân sách) bắt buộc một lần sau khi tạo tài khoản, sửa ở trang cá nhân; danh mục và thương hiệu lấy từ catalog; AI đọc qua API nội bộ có token, chỉ dùng làm gợi ý mềm |

### 2.3. Luồng sử dụng chính

**Khám phá và so sánh:** tìm hoặc lọc sản phẩm → mở chi tiết → xem giá tại nhà bán đang xem và bảng giá cùng cấu hình ở các nhà bán khác → bấm sang trang sản phẩm đó của nhà bán khác trên web, xem lịch sử giá nếu cần → mở trang nhà bán để mua. Mua hàng diễn ra ngoài Smart Store Web.

**Tài khoản:** đăng ký bằng email và số điện thoại → chọn nhận mã qua email hoặc SMS → nhập mã → tự đăng nhập (kênh còn lại xác thực sau ở trang cá nhân). Quên mật khẩu: nhập email hoặc số điện thoại → nhận mã → đặt mật khẩu mới → đăng nhập lại.

**Lưu nhu cầu:** đăng nhập → thêm chào bán còn hàng vào giỏ → điều chỉnh số lượng hoặc xóa → đăng nhập lại vẫn còn. Món hết hàng hoặc tin đã rời catalog chuyển xuống mục “Sản phẩm không khả dụng”, không tính vào tổng; có hàng lại thì mua được lại.

**Nhận đề xuất:** chọn danh mục, ngân sách, RAM → hệ thống lọc các chào bán còn hàng (gồm sắp hết hàng), rẻ trước → lưu yêu cầu, kết quả và giá lúc đề xuất. Nhu cầu nhập bằng văn bản hiện chỉ được lưu; score luôn NULL.

**Hội thoại:** đăng nhập → mở trợ lý → gửi câu hỏi → lưu cặp tin USER/ASSISTANT và thẻ sản phẩm → xem lại hoặc tiếp tục. Câu trả lời hiện theo kịch bản mẫu.

**Quản trị:** Admin đăng nhập → xem thống kê → kiểm tra tài khoản và độ mới dữ liệu theo nhà bán → đổi role/status khi cần. Dữ liệu nguồn sai thuộc phần xử lý của nhóm dữ liệu.

### 2.4. Các phần cần làm tiếp

| Phần việc | Nội dung còn thiếu |
| --- | --- |
| Dữ liệu từ pipeline | Khóa ổn định giữa các lần nạp, chất lượng gom model, trường tình trạng máy (mới/trưng bày), ảnh và mô tả đúng sản phẩm, cập nhật FPT Shop, lịch crawl |
| Máy trưng bày | Cách web xử lý tin trưng bày/demo khi tính giá tốt nhất, so sánh và đề xuất (người phụ trách web chốt sau) |
| Tích hợp AI (để tính sau) | Thay provider mẫu; chốt mã trả về (tin đăng/sản phẩm), score, model, timeout/fallback, xử lý nhu cầu tự do |
| Cá nhân hóa (để tính sau) | Dữ liệu được phép dùng, điều kiện đủ dữ liệu, cách lưu trạng thái |
| Gửi sự kiện (để tính sau) | Giao thức với nhóm dữ liệu, xác nhận tiếp nhận, retry, chính sách lưu/xóa |
| Tài khoản | Nối dịch vụ gửi email và SMS thật (thay `SimulatedCodeSender`, tắt `VERIFICATION_REVEAL_CODE`); trước khi đó, trên production chưa ai nhận được mã nên chỉ tài khoản cũ đăng nhập được |
| Database | Xóa schema `serving` trống bằng migration mới. Cách cập nhật catalog của `web_app` và quyền các role Neon do Minh Khôi quyết |
| Chuẩn bị triển khai | Phân quyền DB riêng, cấp Admin production, giới hạn tốc độ đăng nhập, phiên khi chạy nhiều instance |

Các phần chưa triển khai vẫn thuộc kế hoạch hoàn thiện và không được ghi nhận là đã xong chỉ vì đã có use case, cột dữ liệu hoặc interface trong code.
