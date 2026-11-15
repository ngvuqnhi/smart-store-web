# Tổng kết công việc và chức năng Smart Store Web

Cập nhật ngày **05/11/2026** theo code, cấu hình, SQL và tài liệu hiện có trong repository.

Smart Store Web là website hỗ trợ tìm kiếm sản phẩm công nghệ, chọn cấu hình, so sánh chào bán giữa các nhà cung cấp, nhận đề xuất và chuyển sang trang nhà cung cấp để mua. Project hiện đã có backend và giao diện nối PostgreSQL bằng dữ liệu mẫu. Tích hợp dữ liệu Gold, AI thật và cá nhân hóa chưa hoàn thành.

Tài liệu này gồm hai phần: **những công việc đã thực hiện**, sau đó là **chức năng và trạng thái của project**. Đây là tổng kết trạng thái hiện tại, không phải nhật ký commit hoặc xác nhận hệ thống đã sẵn sàng triển khai công khai.

## 1. Những công việc đã thực hiện

### 1.1. Thống nhất phạm vi và quy tắc nghiệp vụ

- Xác định website dừng ở tìm kiếm, so sánh, đề xuất và chuyển người dùng sang nhà cung cấp; không xử lý đơn hàng, thanh toán, vận chuyển.
- Loại bỏ phương án tài khoản nhà bán, nhà bán tự sửa giá và Admin duyệt thay đổi giá. Nhà cung cấp là dữ liệu nguồn, không phải vai trò đăng nhập.
- Thống nhất tài khoản trong hệ thống chỉ có CUSTOMER và ADMIN. Khách chưa đăng nhập vẫn được sử dụng các chức năng công khai; dữ liệu cá nhân cần phiên đăng nhập.
- Tách mẫu sản phẩm, biến thể cấu hình và chào bán. Chỉ so sánh giá giữa các nhà cung cấp khi cùng biến thể; phạm vi sản phẩm là hàng mới.
- Thống nhất giỏ nhu cầu, hoạt động, lịch sử đề xuất và hội thoại lưu trong database. Đăng xuất không xóa các dữ liệu này.
- Thống nhất giá dùng `NUMERIC(19,2)` ở PostgreSQL, `BigDecimal` ở Java, đơn vị VND; giá chưa biết là NULL.
- Dùng trạng thái IN_STOCK, LOW_STOCK, OUT_OF_STOCK, UNKNOWN; không giả định có số lượng tồn kho. Số lượng trong giỏ là nhu cầu của người dùng, không giữ hàng.

### 1.2. Rà soát và hoàn thiện bộ sơ đồ

Đã chỉnh lại tên chức năng, vai trò, quan hệ và bố cục các sơ đồ theo phạm vi đã thống nhất. Mỗi loại hiện giữ một file chính; sheet đầu là tổng quan đầy đủ, các sheet sau trình bày từng nhóm.

| Sơ đồ | Nội dung hiện có | File |
| --- | --- | --- |
| Use case UML | 25 use case, 5 actor, 40 association trực tiếp và 4 extend trên sheet tổng quan; tổng cộng 5 sheet | [use-case-final.drawio](diagrams/use-case-final.drawio) |
| ERD Chen | 12 thực thể, 16 quan hệ, thuộc tính và lực lượng tham gia; tổng cộng 5 sheet | [erd-chen-final.drawio](diagrams/erd-chen-final.drawio) |
| Schema quan hệ | 15 bảng, 13 khóa ngoại, cột/kiểu dữ liệu/ràng buộc; tổng cộng 6 sheet | [schema-decimal.drawio](diagrams/schema-decimal.drawio) |

Đã bỏ quan hệ extend không phù hợp giữa đăng ký, đăng nhập và đăng xuất; actor nối trực tiếp tới chức năng họ sử dụng. Chức năng dùng chung không bị nhân đôi trong tổng quan. Sơ đồ vẫn bao gồm AI và DE theo phạm vi hoàn thiện của đồ án, dù hai tích hợp này chưa chạy trong backend.

Đã đổi ký hiệu cột tùy chọn từ `?` sang `NULL`, đổi `categories.icon` thành `icon_url TEXT`, thống nhất năm cột tiền/ngân sách và giữ timestamp đúng kiểu dữ liệu. Ba quan hệ nhiều–nhiều có thuộc tính được ánh xạ thành `cart_items`, `recommendation_results`, `chat_message_products`.

### 1.3. Triển khai database và dữ liệu mẫu

Đã bật Flyway và đồng bộ [V1__init_schema.sql](../src/main/resources/db/migration/V1__init_schema.sql) với schema hiện hành. Database chia thành hai schema:

| Schema | Các bảng | Trách nhiệm |
| --- | --- | --- |
| `serving` | categories, products, product_variants, suppliers, offers, price_history | Catalog và giá; hiện được nạp bằng seed, sau này nhận dữ liệu từ pipeline Gold; code web chỉ đọc |
| `app` | users, carts, cart_items, events, recommendation_requests, recommendation_results, chat_conversations, chat_messages, chat_message_products | Dữ liệu phát sinh từ hoạt động của website |

Đã thêm khóa chính/khóa ngoại, ràng buộc duy nhất, kiểm tra giá, số lượng giỏ, role/status, kiểu JSON object và các chỉ mục phục vụ truy vấn. Mỗi tài khoản có tối đa một giỏ; email duy nhất không phân biệt hoa thường. Không cascade xóa catalog vào dữ liệu đang tham chiếu.

[V2__sample_catalog.sql](../src/main/resources/db/dev/V2__sample_catalog.sql) cung cấp bộ mẫu:

| Thành phần | Số lượng |
| --- | --- |
| Danh mục | 8 |
| Sản phẩm | 14 |
| Biến thể | 19 |
| Nhà cung cấp | 6 |
| Chào bán | 114 |
| Mốc lịch sử giá | 228 |

Bộ mẫu có nhiều cấu hình laptop, giá chưa biết và các trạng thái còn/hết/chưa rõ hàng để kiểm tra nghiệp vụ. Sáu tên nguồn hiện dùng là FPT Shop, CellphoneS, PhongVũ, Thuận Computer, Hoàng Hà Mobile và Phúc Anh. **Đã xác nhận NVT là Thuận Computer; giữ mã nguồn `nvt`, hiển thị Thuận Computer.** Giá và tình trạng là giả lập; URL mua dùng example.com, không phải link bán hàng thật.

Seed và tài khoản mẫu chỉ được cấu hình cho dev/test. Đã tách cấu hình prod; V3 cập nhật tên nguồn nvt thành Thuận Computer ở dev/test; V1/V2/V3 đã áp dụng không được sửa lại, thay đổi tiếp theo cần migration mới với số chưa trùng, từ V4.

### 1.4. Xây dựng backend

Backend sử dụng Java 21, Spring Boot 3.5, Spring MVC, Spring Security, JDBC, Flyway và PostgreSQL. Các nhóm chức năng đã có code và API:

| Nhóm code | Công việc đã thực hiện |
| --- | --- |
| `user` | Đăng ký, lấy/cập nhật hồ sơ, tài khoản đang đăng nhập; lưu trữ bảng tài khoản |
| `config` | Bảo mật phiên, đăng nhập/đăng xuất, CSRF, BCrypt, JSON decimal và tài khoản mẫu |
| `product` | Đọc danh mục/nhà cung cấp/sản phẩm/biến thể/chào bán, tìm kiếm, lịch sử giá, chuyển trang nguồn |
| `cart` | Đọc giỏ, đặt số lượng, xóa món; kiểm tra người sở hữu và offer khả dụng; lưu transaction |
| `tracking` | Nhận batch sự kiện, kiểm tra dữ liệu, gắn user/session phía server, chống trùng UUID, đọc lịch sử |
| `recommendation` | Lọc chào bán, lưu đầu vào/kết quả/giá lúc đề xuất; đọc lịch sử theo chủ sở hữu |
| `chatbot` | Lưu hội thoại/tin nhắn/thẻ sản phẩm, kiểm tra chủ sở hữu, giữ thứ tự tin nhắn; gọi trợ lý ngoài transaction |
| `admin` | Thống kê cơ bản, quản lý role/status tài khoản và kiểm tra timestamp catalog theo nguồn |
| `common` | Lỗi API dùng chung và xử lý JSON; `ApiErrors` ánh xạ lỗi validation/nghiệp vụ/ràng buộc DB thành phản hồi phù hợp |
| `home/controller` | Render các trang Thymeleaf từ dữ liệu database |

Đã tách `RecommendationProvider` và `ChatProvider` để thay dịch vụ mẫu khi có hợp đồng tích hợp thật. Provider đề xuất hiện lọc theo dữ liệu có cấu trúc; provider chat hiện trả lời theo kịch bản, không gọi mô hình AI.

### 1.5. Xác thực, phân quyền và kiểm tra dữ liệu

- Mật khẩu được băm BCrypt; tự đăng ký luôn tạo CUSTOMER, không nhận role do client tự khai.
- Đăng nhập dùng session; các thao tác ghi cần CSRF, kể cả đăng ký và đăng nhập.
- Kiểm tra quyền sở hữu đối với giỏ, lịch sử đề xuất và hội thoại; user ID lấy từ phiên xác thực.
- Đọc lại trạng thái/quyền tài khoản trên mỗi request để khóa hoặc hạ quyền có hiệu lực với phiên đang mở.
- Không cho Admin tự khóa/hạ quyền tài khoản đang thao tác; bảo đảm còn ít nhất một Admin hoạt động qua API quản lý quyền.
- Kiểm tra kích thước/kiểu dữ liệu đầu vào, loại sự kiện, giới hạn batch, số lượng giỏ và tham chiếu sản phẩm–chào bán.
- Trả tiền qua JSON dưới dạng chuỗi decimal để tránh mất chính xác ở trình duyệt.

Session hiện ở bộ nhớ ứng dụng, timeout 30 phút; restart cần đăng nhập lại nhưng dữ liệu nghiệp vụ trong DB vẫn giữ. Chưa triển khai session dùng chung cho nhiều instance hoặc cơ chế giới hạn tốc độ đăng nhập.

### 1.6. Nối giao diện với backend

Đã nối các trang catalog, chi tiết, so sánh, tài khoản, giỏ, đề xuất, hội thoại và Admin với database/API. Các JavaScript chính gồm `api.js`, `account.js`, `cart.js`, `tracking.js`, `recommendation.js`, `chatbot.js`.

Giỏ không còn lưu chính trong localStorage. Giao diện đọc lại giỏ từ server, cập nhật số lượng và giữ dữ liệu sau khi đăng nhập lại. Đã sửa lỗi bỏ lỡ thao tác thêm vào giỏ lúc đang tải dữ liệu, đồng thời sửa bố cục và loại bỏ CSS giỏ cũ không dùng.

Đã bỏ điểm AI/rating gán sẵn và số lượng tồn kho giả khỏi luồng catalog. Gợi ý và chat có thông báo rõ đang là bản mẫu. Giao diện hiện còn dùng SVG nội bộ cho hình minh họa, chưa sử dụng các URL ảnh catalog để thay toàn bộ hình.

### 1.7. Ghi nhận hành vi và lưu lịch sử

Đã triển khai bảy loại sự kiện: `page_view`, `product_view`, `search`, `add_to_cart`, `recommendation_view`, `chatbot_open`, `outbound_click`.

Browser gửi batch tới `EventController`; backend lưu trong `app.events`, lấy user/session từ phía server và chống trùng theo UUID khi gửi lại. `sessionStorage` chỉ giữ hàng đợi tạm, không thay thế database. Đã có tùy chọn tạm dừng ghi nhận hành vi; giỏ, chat và yêu cầu đề xuất vẫn được lưu để phục vụ chức năng.

Worker gửi sự kiện sang DE chưa triển khai; `synced_at` vẫn NULL. Hàng đợi browser có giới hạn và không bảo đảm giao nhận khi đóng tab. Các chi tiết về retry, opt-out và nhận diện phiên được ghi trong [tracking-events.md](tracking-events.md).

### 1.8. Dọn project và đồng bộ tài liệu

Đã loại bỏ các thành phần được thay thế: `DemoCatalog` lưu dữ liệu trong bộ nhớ, template kết quả đề xuất cũ, test giỏ dựa trên localStorage và các phiên bản sơ đồ cũ. Giữ ba bản vẽ hiện hành cùng ảnh xem trước và tài liệu còn phục vụ đồ án.

Đã đối chiếu và cập nhật README cùng bảy tài liệu chuyên đề:

| Tài liệu | Nội dung |
| --- | --- |
| [README](../README.md) | Tổng quan, chạy local, cấu hình và kiểm thử |
| [architecture.md](architecture.md) | Kiến trúc, trách nhiệm module, ranh giới và giới hạn triển khai |
| [database.md](database.md) | Bảng, khóa, kiểu dữ liệu, quy tắc và migration |
| [api-contracts.md](api-contracts.md) | Endpoint, quyền, request/response và giới hạn thực tế |
| [tracking-events.md](tracking-events.md) | Loại sự kiện, ingest, retry, opt-out và lưu lịch sử |
| [gold-data-requirements.md](gold-data-requirements.md) | Yêu cầu dữ liệu web và những điểm chưa chốt với DE/AI |
| [diagram-data-mapping.md](diagram-data-mapping.md) | Đối chiếu đủ 25 use case với dữ liệu và trạng thái code |
| [diagram-review.md](diagram-review.md) | Quyết định thiết kế, ký pháp và kết quả rà soát sơ đồ |

Đã tách rõ nội dung đã chạy, đang dùng mẫu và còn chờ tích hợp. Các phản hồi Gold chỉ được ghi theo trao đổi đã cung cấp; mã chung sản phẩm và giao thức đồng bộ còn cần chốt. Riêng NVT đã được người dùng xác nhận là Thuận Computer. Không sửa tài liệu Gold do phía DE thiết kế.

### 1.9. Kiểm thử và kiểm tra đã thực hiện

Kết quả lượt kiểm thử backend ngày **05/11/2026**, trước khi soạn tài liệu tổng kết này:

| Kiểm tra | Kết quả đã ghi nhận |
| --- | --- |
| Build Maven | Thành công |
| Java, gồm StorefrontTest và BackendIntegrationTest | 24 lượt kiểm thử đạt trên PostgreSQL |
| JavaScript | 2 kiểm thử đạt về định dạng tiền và request/CSRF |
| SQL so với schema draw.io | 15 bảng, kiểu/nullability các cột và 13 FK khớp |
| Trình duyệt | Đăng ký/đăng nhập; giỏ giữ sau đăng nhập lại; đề xuất; mở lại chat/lịch sử; dashboard Admin hoạt động trong lượt thử |
| Tài liệu và sơ đồ | Liên kết nội bộ, cấu trúc bảng Markdown, XML và tham chiếu đối tượng sơ đồ hợp lệ |

Đã có [check-schema.py](../scripts/check-schema.py) và [test-backend.sh](../scripts/test-backend.sh) để hỗ trợ kiểm tra lại. Các kết quả trên xác nhận phạm vi đã thử với dữ liệu mẫu; chưa phải kiểm thử tải, tích hợp Gold/AI hoặc vận hành production. Lượt soạn tài liệu này không chạy lại bộ kiểm thử runtime.

## 2. Chức năng của project

### 2.1. Nhóm người dùng và hệ thống tham gia

| Đối tượng | Quyền hoặc vai trò |
| --- | --- |
| Khách chưa đăng nhập | Xem và tìm sản phẩm, lọc/sắp xếp, so sánh, xem lịch sử giá/nhà cung cấp, nhận đề xuất chung, mở link nguồn, đăng ký/đăng nhập |
| Người dùng có tài khoản và đã đăng nhập | Dùng chức năng công khai; thêm giỏ, lưu/xem lịch sử của mình, cập nhật hồ sơ, dùng chat và tiếp tục hội thoại |
| Admin | Quản lý quyền/trạng thái tài khoản, xem thống kê và thông tin dữ liệu nguồn; không sửa giá hoặc catalog trực tiếp |
| AI / dịch vụ đề xuất | Thành phần ngoài trong thiết kế đích; hiện được thay bằng provider mẫu |
| DE / Pipeline Gold | Thành phần ngoài dự kiến cung cấp catalog/giá và nhận events; chưa tích hợp |

Người đã có tài khoản nhưng chưa đăng nhập chỉ sử dụng quyền công khai. Nhà cung cấp không có tài khoản thao tác trên Smart Store Web.

### 2.2. Danh sách đầy đủ 25 use case và trạng thái

“Đã có” dưới đây nghĩa là chức năng đã được triển khai với database và dữ liệu mẫu. Không đồng nghĩa đã có dữ liệu crawl thật hoặc AI thật.

| STT | Chức năng | Hành vi và trạng thái hiện tại |
| --- | --- | --- |
| 1 | Xem danh sách sản phẩm | Đã có catalog từ DB; HTML chưa phân trang, API có phân trang sau khi tải dữ liệu |
| 2 | Tìm kiếm sản phẩm | Đã có tìm kiếm không dấu, xét tên/hãng/danh mục và các biến thể |
| 3 | Lọc sản phẩm | Catalog lọc danh mục/còn hàng; ngân sách và cấu hình được lọc trong chức năng đề xuất |
| 4 | Sắp xếp sản phẩm | Có giá tăng/giảm; featured hiện sắp theo ID, chưa có thuật toán xếp hạng nổi bật |
| 5 | Xem chi tiết sản phẩm | Có thông tin sản phẩm, danh sách biến thể và chào bán của cấu hình được chọn |
| 6 | So sánh giá cùng biến thể | Có so sánh giữa nguồn; bảng tổng hợp dùng cấu hình mặc định, chi tiết cho đổi cấu hình |
| 7 | Xem lịch sử giá | Có danh sách mốc giá/tình trạng theo offer; chưa có biểu đồ |
| 8 | Xem thông tin nhà cung cấp | Có thông tin sáu nguồn mẫu và các chào bán liên quan |
| 9 | Nhận đề xuất sản phẩm và nhà cung cấp | Có bộ lọc FALLBACK theo danh mục/ngân sách/brand/ram/storage; tối đa 10 offer, có thể lặp sản phẩm từ nguồn khác; chưa diễn giải nhu cầu tự nhập |
| 10 | Mở trang sản phẩm tại nhà cung cấp | Có redirect tới HTTPS URL đã lưu; URL seed hiện là example.com |
| 11 | Đăng ký tài khoản | Tạo CUSTOMER, kiểm tra email duy nhất và băm mật khẩu; chưa tự đăng nhập sau đăng ký |
| 12 | Đăng nhập | Xác thực tài khoản ACTIVE, tạo phiên để dùng chức năng cá nhân |
| 13 | Đăng xuất | Hủy phiên, giữ giỏ và lịch sử trong DB |
| 14 | Quản lý giỏ nhu cầu | Thêm/sửa số lượng 1–99/xóa; kiểm tra giá và trạng thái offer; không giữ tồn kho, không tạo đơn |
| 15 | Xem lịch sử đã xem và đề xuất | Profile hiện 50 sự kiện mọi loại và 100 request gần nhất; chưa có màn hình riêng chỉ liệt kê sản phẩm đã xem hoặc nút tải thêm |
| 16 | Xem lại và tiếp tục hội thoại | Có lịch sử theo tài khoản và mở lại nội dung; UI chưa có nút tạo hội thoại mới khi đã có lịch sử |
| 17 | Cập nhật hồ sơ và tùy chọn tracking | Có cập nhật họ tên và trackingOptOut; chưa có đổi email/mật khẩu |
| 18 | Chat tư vấn sản phẩm | Có gửi/lưu tin nhắn và nhận trả lời theo kịch bản; chưa dùng AI hoặc hiểu ngữ cảnh hội thoại |
| 19 | Cá nhân hóa đề xuất | Chưa triển khai; personalized luôn false |
| 20 | Xem thẻ sản phẩm trong câu trả lời | Có tối đa 3 thẻ theo danh mục nhận diện bằng mã danh mục; chưa phải kết quả do AI tạo |
| 21 | Xem thống kê hoạt động website | Có số tài khoản, events, request, sản phẩm active và events chưa gửi DE; chưa có báo cáo phân tích sâu |
| 22 | Quản lý tài khoản và phân quyền | Admin đổi CUSTOMER/ADMIN và ACTIVE/LOCKED; API hiện lấy tối đa 200 tài khoản |
| 23 | Kiểm tra dữ liệu và thời điểm cập nhật giá | Có số offer và timestamp theo nguồn từ dữ liệu mẫu; chưa có cảnh báo dữ liệu cũ hoặc sửa catalog |
| 24 | Đồng bộ catalog/giá từ Gold | Chưa có pipeline; hiện dùng seed Flyway dev/test |
| 25 | Gửi sự kiện hành vi sang DE | Chưa có worker; events hiện lưu chờ trong DB |

### 2.3. Luồng sử dụng chính

**Khám phá và so sánh:** người dùng tìm hoặc lọc sản phẩm → mở chi tiết → chọn cấu hình → xem giá/tình trạng giữa các nguồn → xem lịch sử giá nếu cần → mở trang sản phẩm tại nhà cung cấp. Mua hàng diễn ra ngoài Smart Store Web.

**Lưu nhu cầu:** người dùng đăng nhập → thêm chào bán khả dụng vào giỏ → điều chỉnh số lượng hoặc xóa → đăng xuất → đăng nhập lại để tiếp tục. Chào bán ngừng hiển thị vẫn được giữ trong giỏ để xem/xóa; tổng giá biết được không bảo đảm mọi món còn hàng.

**Nhận đề xuất:** người dùng chọn danh mục, ngân sách và RAM trên form → hệ thống lọc các offer hợp lệ → sắp theo giá → lưu request, kết quả và giá tại thời điểm đề xuất. API còn hỗ trợ brand/storage. Nhu cầu nhập bằng văn bản hiện chỉ được lưu, chưa dùng để suy luận; score luôn NULL.

**Hội thoại:** người dùng đăng nhập → mở trợ lý → gửi câu hỏi → hệ thống lưu cặp tin USER/ASSISTANT và thẻ sản phẩm → xem lại hoặc tiếp tục từ profile. Câu trả lời hiện được tạo bằng kịch bản mẫu.

**Quản trị:** Admin đăng nhập → xem thống kê → kiểm tra tài khoản và dữ liệu nguồn → đổi role/status khi cần. Nguồn sai giá hoặc ghép sai cấu hình thuộc phần xử lý dữ liệu của DE trong thiết kế đích.

### 2.4. Các phần cần làm tiếp

| Phần việc | Nội dung còn thiếu |
| --- | --- |
| Hợp đồng Gold | Ánh xạ nguồn Thuận Computer vào mã nvt đã xác nhận; chốt mã chung model/biến thể, ID ổn định, quy ước dữ liệu thiếu, đơn vị thông số, tiền và timestamp |
| Đồng bộ dữ liệu thật | Viết adapter/job, upsert theo khóa, lưu lịch sử, xử lý retry và quan sát đến muộn; thay seed bằng dữ liệu thật |
| Tích hợp AI | Thay provider mẫu; chốt ID/score/model, timeout/fallback, xử lý nhu cầu tự do và đầu ra thẻ sản phẩm |
| Cá nhân hóa | Xác định dữ liệu được phép dùng, điều kiện đủ dữ liệu và cách lưu trạng thái cá nhân hóa |
| Đồng bộ events | Chốt giao thức với DE, source_event_id, xác nhận ingest, retry và chính sách lưu/xóa |
| Hoàn thiện UI và hiệu năng | Phân trang SQL/UI, ảnh thật, lịch sử đã xem riêng, quản lý hội thoại và tối ưu truy vấn catalog |
| Chuẩn bị triển khai | Phân quyền DB riêng, cấp Admin production, giới hạn tốc độ đăng nhập và cơ chế phiên khi chạy nhiều instance |

Các phần chưa triển khai vẫn thuộc kế hoạch hoàn thiện và không được ghi nhận là đã xong chỉ vì đã có use case, cột dữ liệu hoặc interface trong code.
