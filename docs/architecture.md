# Kiến trúc Smart Store Web

Đối chiếu code và cấu hình ngày **01/12/2026**.

Backend hiện chạy trên Java 21, Spring Boot 3.5, Spring MVC/Thymeleaf, Spring Security, JDBC, Flyway và PostgreSQL 14+ (Compose dùng 16.6; lượt kiểm thử local dùng 14.19). Production đọc catalog thật trên database dùng chung Neon (database `web_app`, schema `public` của pipeline; chuyển từ Supabase ngày 24/11); dev/test dùng bản sao cùng cấu trúc với dữ liệu mẫu. AI vẫn là tích hợp đang chờ.

```text
Trình duyệt ──HTML / JSON + session + CSRF──> Spring Boot
                                               │
                         ┌─────────────────────┼──────────────────────┐
                         ↓                     ↓                      ↓
              public.* (pipeline)            app.*           Provider gợi ý/chat
                catalog chỉ đọc        dữ liệu cá nhân ghi      bộ lọc/kịch bản
                ↑            ↑                 │
  Neon web_app (prod) db/dev/V5 (dev/test)     └── events chờ gửi DE
```

## Các lớp và trách nhiệm

Backend theo MVC, chia theo chức năng; mỗi chức năng có cùng các lớp:

```text
vn.nhom05.smartstore.<chức năng>
├── controller/   nhận request, lấy tài khoản/phiên, gọi service, trả kết quả (không SQL, không nghiệp vụ)
├── service/      nghiệp vụ: kiểm tra dữ liệu, quyền sở hữu, transaction, gọi provider
├── repository/   SQL duy nhất ở đây (JdbcTemplate, tham số hóa)
├── dto/          record request/response
└── provider/     điểm thay nguồn bên ngoài (recommendation, chatbot: AI; user: gửi email/SMS)
```

| Chức năng | Trách nhiệm hiện tại |
| --- | --- |
| `home/controller` | Render trang Thymeleaf qua `CatalogService`. |
| `product` | So sánh thông số tối đa 3 sản phẩm (`CatalogService.compare`, trang `/compare`). Catalog từ schema `public` của pipeline: chỉ mục tìm kiếm trong bộ nhớ (`CatalogIndex`), sản phẩm, chào bán, lịch sử giá, URL chuyển trang; không ghi catalog. |
| `user`, `config` | BCrypt, đăng nhập bằng email hoặc số điện thoại qua API, session, CSRF, role/status được đọc lại mỗi request. Xác thực tài khoản bằng mã 6 chữ số (`VerificationService`): đăng ký, quên mật khẩu, đổi email/số điện thoại; mã chỉ lưu bản băm. `CodeSender` là điểm gửi email/SMS, hiện `SimulatedCodeSender` chỉ ghi log. |
| `cart` | Giỏ tài khoản, khóa dòng giỏ khi upsert, số lượng nhu cầu; không suy ra tồn kho số lượng. Món không khả dụng (hết hàng, chưa có giá, nhà bán ẩn, tin đã rời catalog) được giữ, xếp cuối, không tính vào tổng. |
| `tracking` | Kiểm tra batch, đối chiếu product–offer, gắn user từ phiên, chống trùng bằng UUID. |
| `recommendation` | Lọc theo danh mục/ngân sách/bộ lọc; gọi provider ngoài transaction rồi lưu request/result trong một transaction. Provider chưa nối AI. |
| `chatbot` | Kiểm tra chủ sở hữu; lưu tin khách, gọi provider ngoài transaction, rồi lưu trả lời (khóa hội thoại khi ghi để đảm bảo sequence_no). Chỉ gắn thẻ cho mã sản phẩm đang bán. |
| `admin` | Thống kê, quản lý quyền/trạng thái tài khoản, kiểm tra độ mới catalog. Không chỉnh giá. |
| `favorite` | Sản phẩm yêu thích theo tài khoản (lưu, bỏ, xem lại; tối đa 500). Thẻ sản phẩm lấy qua `CatalogService.cardsOf`; mục đã rời catalog vẫn giữ để khách tự bỏ. |
| `preference` | Hồ sơ sở thích (khảo sát 4 câu, Explicit Profile v1): lĩnh vực và ngân sách là danh sách cố định, danh mục và thương hiệu kiểm tra theo catalog (`CatalogService.categoryByCode`, `brands`). Lưu nguyên câu trả lời người dùng chọn, không suy đoán. API nội bộ cho AI xác thực bằng token dịch vụ, không dùng phiên. |
| `common` | Định dạng lỗi API, `ApiException`, JSON, định dạng tiền/tìm kiếm, khóa phiên. |

`ArchitectureTest` kiểm tra quy ước này mỗi lần `./mvnw verify`: chỉ repository dùng JdbcTemplate, controller không gọi thẳng repository, service không đọc HttpSession/request, mọi lớp nằm đúng thư mục lớp, không import `*`.

SQL dùng tham số; Flyway là nguồn DDL duy nhất. DTO catalog được dùng chung cho JSON và Thymeleaf. JSON giữ nguyên hợp đồng cũ: một số response (lịch sử đề xuất, hội thoại, admin) dùng khóa snake_case qua `@JsonNaming`. 

### Đọc catalog nhanh với ~30 nghìn sản phẩm

- **Chỉ mục trong bộ nhớ (`CatalogIndex`)**: mỗi sản phẩm vài trường (tên đã bỏ dấu, danh mục, giá thấp nhất, giá mua được thấp nhất để sắp xếp đúng giá trên thẻ, số nhà bán, còn hàng, danh sách nhà bán, cấu hình RAM/ổ cứng/CPU đã đọc bằng `ProductConfig`). Nạp sẵn ngay khi ứng dụng khởi động (~1,4 giây trên Neon khi khởi động ngày 24/11; trước đó 3–9 giây trên Supabase gói Nano khi dữ liệu chưa có sẵn trong bộ nhớ) và làm mới nền định kỳ `app.catalog-refresh` (mặc định 10 phút); lỗi làm mới thì giữ bản cũ. Tìm kiếm không dấu, lọc, sắp xếp, đếm, phân trang và kiểm tra mã sản phẩm của sự kiện chạy trên chỉ mục trong vài mili giây.
- **Đề xuất**: lọc ứng viên trên chỉ mục (mua được, danh mục, giá mua được thấp nhất, thương hiệu, RAM/ổ cứng so với cấu hình đã đọc qua `SpecMatch`), rồi database kiểm tra chính xác giá và tình trạng từng chào bán theo lô 50 sản phẩm rẻ nhất, dừng khi lô sau không thể rẻ hơn. Trên Supabase gói Nano (trước 24/11), thiếu RAM và bảng thông số bị phình làm truy vấn quét cả danh mục mất 5–11 giây; cách này còn 0,1–0,6 giây.
- **Database chỉ cho phần hiển thị**: mỗi trang danh sách một truy vấn lấy chào bán tốt nhất của đúng 24 sản phẩm; trang chi tiết bốn truy vấn theo khóa (sản phẩm, chào bán, ảnh, thông số); trang nhà bán một truy vấn cho các sản phẩm của trang.
- **Luôn so sánh trực tiếp trên cột bigint** của pipeline để dùng index (ép kiểu cột, ví dụ `listing_key::text = ?`, làm truy vấn chậm hơn ~700 lần). Bảng `app` lưu mã dạng chữ nên khi ghép bảng thì đổi kiểu phía `app` (`CASE WHEN x ~ '^[0-9]+$' THEN x::bigint END`).
- **Quy đổi dữ liệu pipeline** gom ở `CatalogRepository.PRICE`/`AVAILABILITY` (giá 0 là chưa có giá; `REPORTED` + số lượng là còn/hết hàng). Nội dung crawl được làm sạch ở `ProductContent`: mô tả HTML qua danh sách thẻ an toàn (jsoup), tách ô nhiều URL ảnh, chỉ hiện thông số đã chuẩn hóa hoặc thông số thô có tên đọc được.
- **Dev/test cùng cấu trúc production**: `db/dev/V5__public_catalog_mirror.sql` dựng các bảng `public` (khóa bigint, `product_catalog_current`, cùng index) từ dữ liệu mẫu, gồm cả các trường hợp khó của dữ liệu thật, để test chạy đúng câu SQL của production. `V5_1` cập nhật theo dữ liệu ngày 21/11: trạng thái danh mục `CONFIGURED_UNVERIFIED`/`UNKNOWN` và danh mục gốc không có cha nhưng có sản phẩm.
- **Cấu hình (`ProductConfig`)**: RAM và ổ cứng lấy từ thông số của pipeline (tên tiếng Việt hoặc mã CellphoneS như `laptop_ram`, `o_cung_laptop`, cùng bảng tên với trang chi tiết), thiếu thì đọc tên theo vị trí: dãy cấu hình "(i5/ 16GB/ 512GB SSD)" có mục đầu là RAM, dung lượng đi với SSD/HDD là ổ cứng; bỏ bộ nhớ card đồ họa (RTX 3050 6GB). CPU chỉ đọc tên (i5-1235u, ultra7-255u, r5-3500u) vì thông số CPU mỗi nhà bán ghi một kiểu. Giá trị không chắc chắn để trống: hai tin chỉ khác cấu hình khi cùng biết một thuộc tính mà giá trị khác nhau.
- **So sánh giá theo model và cấu hình (`product_group_key`)**: pipeline tạo một sản phẩm cho mỗi trang nhà bán (một listing) và gom cùng model vào `product_groups`, nên theo hướng dẫn của nhóm dữ liệu, web coi các sản phẩm cùng `product_group_key` là một model, **nhưng chỉ so giá các tin cùng cấu hình**: nhóm có tin mâu thuẫn RAM/ổ cứng/CPU được tách thành từng cấu hình, tin không rõ cấu hình trong nhóm như vậy hiển thị riêng, để không mượn giá hay thông số của cấu hình khác (dữ liệu 24/11: 2/346 nhóm, ví dụ Acer Aspire Lite 14 bản 8GB và 16GB). Danh sách, tìm kiếm, trang chủ và "Có thể bạn quan tâm" hiện **mỗi model cùng cấu hình một thẻ** (ghi số nơi bán và giá tốt nhất); số sản phẩm của danh mục cũng đếm theo model để khớp danh sách. Trang chi tiết hiện giá của chính nhà bán đang xem ở khung đầu trang và chào bán của cả model (mỗi listing giữ nhà bán, URL riêng, giá tăng dần, thời điểm ghi nhận `observed_at` theo giờ Việt Nam); thẻ sản phẩm lấy số nhà bán và giá tốt nhất của cả model; trang so sánh mỗi model một dòng. Nhóm có một nhà bán xuất hiện hai lần là gom nhầm nhiều model/cấu hình (ngày 21/11 có 9/146 nhóm, ví dụ "HP EliteBook 6 G1i" gom 35 sản phẩm): web tách theo mã máy đầy đủ trong tên (`ModelCodes`, ví dụ BQ9M6PT, 21QX00LJVN), chỉ ghép hai nhà bán khác nhau có cùng mã và mã đó không lặp ở hai sản phẩm của cùng một nhà bán; phần không tách được hiển thị riêng. Tin của **cùng một nhà bán trùng tên tuyệt đối** (Phong Vũ đăng mỗi máy trưng bày/demo thành một SKU: 1.107 sản phẩm trong 298 nhóm tên, ví dụ 25 tin "Màn hình LCD ASUS VY249HGR") được coi là một sản phẩm: cùng thẻ, và bảng giá giữ **mỗi nhà bán một dòng** (tin đang xem, nếu không thì tin mua được rẻ nhất); tin trùng tên chưa có nhóm cũng gộp thành một thẻ. Dữ liệu mẫu có nhiều listing trên một sản phẩm vẫn chạy như cũ.
- **Không dùng `is_active`/`is_current` làm trạng thái bán** (nhóm dữ liệu xác nhận 22/11): đó là cờ chất lượng của bản Gold (quan sát valid, VERIFIED, không xung đột, phân loại được). Một nguồn crawl lỗi làm cả nguồn thành false (FPT Shop, Phong Vũ) trong khi sản phẩm vẫn bán trên sàn, và cờ đổi theo từng lần chạy Gold. Web hiện mọi sản phẩm/listing; giá và tình trạng lấy từ quan sát hiện hành nếu có, không thì quan sát mới nhất (`CatalogRepository.LATEST_SNAPSHOT`), luôn kèm thời điểm ghi nhận; tình trạng bán lấy từ `is_pre_order`, `stock_status`, `stock_quantity`. Chỉ ẩn chào bán khi nhà bán bị tắt (`retailers.is_active`).
- **Thông số và mô tả**: mỗi nhà bán có dữ liệu khác nhau (Phúc Anh/Thuận/Hoàng Hà/FPT: bảng thông số tên tiếng Việt; CellphoneS: thông số tên dạng mã như `laptop_ram`, mô tả trống; Phong Vũ: chỉ có mô tả, pipeline chưa lấy bảng thông số). Web dịch mã của CellphoneS theo danh sách cho phép (`SpecLabels`, mã khác như `url_path`, `flash_sale_price` bị bỏ), lấy "điểm nổi bật" (`key_selling_points`) làm mô tả khi trống, và mượn bảng thông số của tin đăng cùng model khi sản phẩm không có (ghi rõ nguồn). Trường `description` không đồng đều nên trang chi tiết gọi là **"Thông tin thêm"** và ghi nhà bán đã đăng; `ProductContent` bỏ từng câu quảng cáo: banner khuyến mãi hết hạn (CellphoneS: 2.267/2.455 mô tả và `short_description`), giá lúc crawl, giao hàng, câu SEO "Mua … giá rẻ … free ship" (Hoàng Hà, FPT Shop), AppleCare+, "Test", dòng "TẠI ĐÂY"; dòng gạch đầu dòng thành danh sách; còn dưới 20 ký tự hoặc chỉ lặp tên thì ẩn mục.
- **Ảnh**: ảnh dùng chung cho từ 20 sản phẩm khác tên trở lên là logo/banner của trang mà crawler lấy nhầm (FPT Shop: cả 195 tin là logo hoặc banner đầu trang) nên bị bỏ (`CatalogIndex.siteImages`); tin không còn ảnh mượn ảnh của tin cùng model, không có thì hiện khung trống. Thẻ sản phẩm dùng bản thu nhỏ của CDN CellphoneS (`/358x/`, ~20 KB thay vì PNG gốc tới 735 KB; trang danh sách trước đó tải ~5,8 MB ảnh). "Có thể bạn quan tâm" ưu tiên còn hàng rồi giá gần sản phẩm đang xem.
- **Danh mục trùng tên được gộp**: pipeline có hai bộ danh mục (cấu hình và gốc nhà bán), nhiều mục cùng tên tiếng Việt (`computer_components`/`components`/`pc_components` đều là "Linh kiện máy tính"). Web gộp mục cùng tên thành một, mã đại diện là khóa nhỏ nhất; lọc theo mục gộp gồm mọi danh mục cùng tên và danh mục con, mã cũ vẫn dùng được.
- **Danh mục**: không lọc theo giá trị "đang dùng" của `category_status` (pipeline đã đổi từ `active` sang `CONFIGURED_UNVERIFIED`/`UNKNOWN`), chỉ bỏ danh mục ngừng dùng. Link trên giao diện lấy từ dữ liệu, không ghi cứng khóa danh mục vì pipeline có thể cấp lại khóa khi nạp lại.

## Phiên và quyền

Session JSESSIONID ở bộ nhớ ứng dụng; cookie HttpOnly, SameSite=Lax, Secure ở prod. Tài khoản chưa xác thực email lẫn số điện thoại không đăng nhập được (xác thực một trong hai là đủ, người dùng chọn): `DaoAuthenticationProvider` kiểm tra sau khi mật khẩu đúng (mật khẩu sai vẫn chỉ trả 401, không lộ trạng thái), ghi mã tài khoản vào phiên ở trạng thái chờ xác thực và trả 403 `verificationRequired`. Xác thực xong thì web tự đăng nhập và đổi mã phiên. Tài khoản tạo trước ngày 25/11 (V6) và hai tài khoản thử được coi là đã xác thực email. Trang HTML công khai theo GET, trừ `/cart`, `/profile` (cùng các trang đổi riêng `/profile/email`, `/profile/phone`, `/profile/password`, `/profile/verify`), `/admin`, cùng `/favorites`, `/onboarding` và `/profile/preferences` (khảo sát sở thích, chỉ khách hàng; khách hàng chưa làm khảo sát được giao diện đưa tới `/onboarding`); đường dẫn lạ trả trang 404, tham số sai trả trang 4xx (`templates/error`). Vai trò/trạng thái tài khoản được đọc lại mỗi request, trừ CSS/JS/ảnh (mỗi trang ~10 tệp, database ở xa). Tất cả thao tác ghi, kể cả login và register, cần CSRF. Trang HTML riêng tư chuyển tới `/login`; API trả 401. Account ID lấy từ phiên, không nhận userId/role từ body đăng ký hoặc API cá nhân. Khóa hoặc hạ quyền được áp dụng cho phiên đang dùng. Phiên mất khi restart; dữ liệu nghiệp vụ vẫn lưu DB.

Quy tắc đọc/ghi hiện được thực hiện trong code, chưa cưỡng chế bằng credential riêng: catalog `public` chỉ được runtime đọc, dù role `webui_app` là chủ mọi bảng trong `web_app`; seed dev/test mô phỏng dữ liệu đầu ra pipeline. Schema `serving` trong V1 là thiết kế cũ, web không còn đọc. Ở local và trên Neon, cùng một tài khoản DB chạy Flyway và ứng dụng. Khi triển khai thật phải tách credential migration/pipeline/runtime và cấp SELECT cho runtime trên catalog `public`. Các bảng `public` chép từ Supabase còn bật RLS không policy (chủ bảng không bị chặn); không đưa password database vào frontend.

## Trình duyệt

`api.js` lấy CSRF và tài khoản hiện tại, truyền cookie cùng nguồn, xử lý lỗi. Tiền JSON là chuỗi decimal; formatter dùng BigInt cho phần nguyên để tránh mất chính xác. `account.js`, `cart.js`, `recommendation.js`, `chatbot.js` gọi API thật. `tracking.js` giữ hàng đợi tạm trong sessionStorage, gửi UUID cố định, bỏ những bản đã được xác nhận. Không còn giỏ hoặc lịch sử cá nhân chính trong localStorage. Hàng đợi tracking là tạm thời, không bảo đảm giao nhận; đọc [tracking-events.md](tracking-events.md) về giới hạn owner/session và opt-out. Thêm vào giỏ chờ dữ liệu giỏ ban đầu tải xong trước khi tính số lượng mới.

## Giới hạn triển khai hiện tại

- Ảnh sản phẩm lấy thẳng từ CDN của nhà bán; ảnh hỏng hoặc bị chặn thì hiện icon danh mục (ảnh nhỏ hỏng thì ẩn).
- Catalog chưa có bộ lọc cấu hình/ngân sách riêng; API đề xuất hỗ trợ brand/ram/storage, form chỉ có RAM. Bảng so sánh giá chỉ gồm các model pipeline đã gom được ở từ hai nhà bán (22/11: 374 model khi tính cả listing ngoài bản Gold hiện hành).
- Profile hiện 50 events, 100 request và 100 hội thoại gần nhất; UI chưa tải thêm. Tin nhắn hội thoại chưa phân trang.
- Dashboard là 5 số đếm; trang độ mới nguồn đếm mọi listing và dùng MAX timestamp (thấy được nguồn crawl chậm như FPT Shop dừng ở 20/10), chưa có kiểm tra chất lượng dữ liệu.
- Provider mẫu chưa thực hiện cá nhân hóa, hiểu nhu cầu tự do hay ngữ cảnh hội thoại. Service đề xuất ghi FALLBACK; schema dành sẵn SUCCESS/FAILED cho bước sau.

## Ranh giới tích hợp đang chờ

- Gold: ID chung theo cấu hình, ánh xạ source listing, ID ổn định, độ mới/nhịp đồng bộ và trạng thái tồn kho.
- RecommendationProvider: hiện FALLBACK, không score/cá nhân hóa, không diễn giải nhu cầu tự do; thay provider khi hợp đồng AI được chốt.
- ChatProvider: trả lời theo kịch bản, có nhãn rõ ràng. Không gọi nhà cung cấp AI, không cần API key.
- Events: lưu bền vững trong app.events; chưa có worker gửi DE. synced_at chỉ được cập nhật sau xác nhận ingest ở bước tích hợp.
- Không có endpoint nhà bán gửi giá hoặc tự đăng ký SELLER.
