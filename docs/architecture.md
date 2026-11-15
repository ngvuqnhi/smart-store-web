# Kiến trúc Smart Store Web

Đối chiếu code và cấu hình ngày **05/11/2026**.

Backend hiện chạy trên Java 21, Spring Boot 3.5, Spring MVC/Thymeleaf, Spring Security, JDBC, Flyway và PostgreSQL 14+ (Compose dùng 16.6; lượt kiểm thử local dùng 14.19). Production đọc catalog thật trên Supabase (schema `public` của pipeline); dev/test dùng bản sao cùng cấu trúc với dữ liệu mẫu. AI vẫn là tích hợp đang chờ.

```text
Trình duyệt ──HTML / JSON + session + CSRF──> Spring Boot
                                               │
                         ┌─────────────────────┼──────────────────────┐
                         ↓                     ↓                      ↓
              public.* (pipeline)            app.*           Provider gợi ý/chat
                catalog chỉ đọc        dữ liệu cá nhân ghi      bộ lọc/kịch bản
                ↑            ↑                 │
   Supabase (prod)   db/dev/V5 (dev/test)      └── events chờ gửi DE
```

## Các lớp và trách nhiệm

Backend theo MVC, chia theo chức năng; mỗi chức năng có cùng các lớp:

```text
vn.nhom05.smartstore.<chức năng>
├── controller/   nhận request, lấy tài khoản/phiên, gọi service, trả kết quả (không SQL, không nghiệp vụ)
├── service/      nghiệp vụ: kiểm tra dữ liệu, quyền sở hữu, transaction, gọi provider
├── repository/   SQL duy nhất ở đây (JdbcTemplate, tham số hóa)
├── dto/          record request/response
└── provider/     (recommendation, chatbot) điểm thay nguồn AI
```

| Chức năng | Trách nhiệm hiện tại |
| --- | --- |
| `home/controller` | Render trang Thymeleaf qua `CatalogService`. |
| `product` | Catalog từ schema `public` của pipeline: chỉ mục tìm kiếm trong bộ nhớ (`CatalogIndex`), sản phẩm, chào bán, lịch sử giá, URL chuyển trang; không ghi catalog. |
| `user`, `config` | BCrypt, đăng nhập form qua API, session, CSRF, role/status được đọc lại mỗi request. |
| `cart` | Giỏ tài khoản, khóa dòng giỏ khi upsert, số lượng nhu cầu; không suy ra tồn kho số lượng. |
| `tracking` | Kiểm tra batch, đối chiếu product–offer, gắn user từ phiên, chống trùng bằng UUID. |
| `recommendation` | Lọc theo danh mục/ngân sách/bộ lọc; gọi provider ngoài transaction rồi lưu request/result trong một transaction. Provider chưa nối AI. |
| `chatbot` | Kiểm tra chủ sở hữu; lưu tin khách, gọi provider ngoài transaction, rồi lưu trả lời (khóa hội thoại khi ghi để đảm bảo sequence_no). Chỉ gắn thẻ cho mã sản phẩm đang bán. |
| `admin` | Thống kê, quản lý quyền/trạng thái tài khoản, kiểm tra độ mới catalog. Không chỉnh giá. |
| `common` | Định dạng lỗi API, `ApiException`, JSON, định dạng tiền/tìm kiếm, khóa phiên. |

`ArchitectureTest` kiểm tra quy ước này mỗi lần `./mvnw verify`: chỉ repository dùng JdbcTemplate, controller không gọi thẳng repository, service không đọc HttpSession/request, mọi lớp nằm đúng thư mục lớp, không import `*`.

SQL dùng tham số; Flyway là nguồn DDL duy nhất. DTO catalog được dùng chung cho JSON và Thymeleaf. JSON giữ nguyên hợp đồng cũ: một số response (lịch sử đề xuất, hội thoại, admin) dùng khóa snake_case qua `@JsonNaming`. 

### Đọc catalog nhanh với ~30 nghìn sản phẩm

- **Chỉ mục trong bộ nhớ (`CatalogIndex`)**: mỗi sản phẩm vài trường (tên đã bỏ dấu, danh mục, giá thấp nhất, số nhà bán, còn hàng, danh sách nhà bán), nạp bằng một truy vấn (~200 ms trên Supabase) và làm mới định kỳ `app.catalog-refresh` (mặc định 10 phút); lỗi làm mới thì giữ bản cũ. Tìm kiếm không dấu, lọc, sắp xếp, đếm, phân trang chạy trên chỉ mục trong vài mili giây.
- **Database chỉ cho phần hiển thị**: mỗi trang danh sách một truy vấn lấy chào bán tốt nhất của đúng 24 sản phẩm; trang chi tiết bốn truy vấn theo khóa (sản phẩm, chào bán, ảnh, thông số); trang nhà bán một truy vấn cho các sản phẩm của trang.
- **Luôn so sánh trực tiếp trên cột bigint** của pipeline để dùng index (ép kiểu cột, ví dụ `listing_key::text = ?`, làm truy vấn chậm hơn ~700 lần). Bảng `app` lưu mã dạng chữ nên khi ghép bảng thì đổi kiểu phía `app` (`CASE WHEN x ~ '^[0-9]+$' THEN x::bigint END`).
- **Quy đổi dữ liệu pipeline** gom ở `CatalogRepository.PRICE`/`AVAILABILITY` (giá 0 là chưa có giá; `REPORTED` + số lượng là còn/hết hàng). Nội dung crawl được làm sạch ở `ProductContent`: mô tả HTML qua danh sách thẻ an toàn (jsoup), tách ô nhiều URL ảnh, chỉ hiện thông số đã chuẩn hóa hoặc thông số thô có tên đọc được.
- **Dev/test cùng cấu trúc production**: `db/dev/V5__public_catalog_mirror.sql` dựng các bảng `public` (khóa bigint, `product_catalog_current`, cùng index) từ dữ liệu mẫu, gồm cả các trường hợp khó của dữ liệu thật, để test chạy đúng câu SQL của production.

## Phiên và quyền

Session JSESSIONID ở bộ nhớ ứng dụng; cookie HttpOnly, SameSite=Lax, Secure ở prod. Tất cả thao tác ghi, kể cả login và register, cần CSRF. Trang HTML riêng tư chuyển tới `/login`; API trả 401. Account ID lấy từ phiên, không nhận userId/role từ body đăng ký hoặc API cá nhân. Khóa hoặc hạ quyền được áp dụng cho phiên đang dùng. Phiên mất khi restart; dữ liệu nghiệp vụ vẫn lưu DB.

Quy tắc đọc/ghi hiện được thực hiện trong code, chưa cưỡng chế bằng credential riêng: catalog `public` chỉ được runtime đọc; seed dev/test mô phỏng dữ liệu đầu ra pipeline. Schema `serving` trong V1 là thiết kế cũ, web không còn đọc. Ở local, cùng một tài khoản DB chạy Flyway và ứng dụng. Khi triển khai thật phải tách credential migration/pipeline/runtime và cấp SELECT cho runtime trên catalog `public`. Chưa cấu hình RLS/Data API Supabase; không đưa password database vào frontend.

## Trình duyệt

`api.js` lấy CSRF và tài khoản hiện tại, truyền cookie cùng nguồn, xử lý lỗi. Tiền JSON là chuỗi decimal; formatter dùng BigInt cho phần nguyên để tránh mất chính xác. `account.js`, `cart.js`, `recommendation.js`, `chatbot.js` gọi API thật. `tracking.js` giữ hàng đợi tạm trong sessionStorage, gửi UUID cố định, bỏ những bản đã được xác nhận. Không còn giỏ hoặc lịch sử cá nhân chính trong localStorage. Hàng đợi tracking là tạm thời, không bảo đảm giao nhận; đọc [tracking-events.md](tracking-events.md) về giới hạn owner/session và opt-out. Thêm vào giỏ chờ dữ liệu giỏ ban đầu tải xong trước khi tính số lượng mới.

## Giới hạn triển khai hiện tại

- UI danh mục/sản phẩm vẫn dùng SVG nội bộ; cột icon_url/image_url đã có nhưng chưa thay hình minh họa trên các thẻ.
- Catalog chưa có bộ lọc cấu hình/ngân sách riêng; API đề xuất hỗ trợ brand/ram/storage, form chỉ có RAM. Tìm kiếm xét mọi biến thể nhưng giá/lọc còn hàng trong danh sách dùng biến thể mặc định.
- Profile hiện 50 events, 100 request và 100 hội thoại gần nhất; UI chưa tải thêm. Tin nhắn hội thoại chưa phân trang.
- Dashboard là 5 số đếm; độ mới nguồn dùng MAX timestamp, chưa có cảnh báo stale hoặc kiểm tra chất lượng dữ liệu.
- Provider mẫu chưa thực hiện cá nhân hóa, hiểu nhu cầu tự do hay ngữ cảnh hội thoại. Service đề xuất ghi FALLBACK; schema dành sẵn SUCCESS/FAILED cho bước sau.

## Ranh giới tích hợp đang chờ

- Gold: ID chung theo cấu hình, ánh xạ source listing, ID ổn định, độ mới/nhịp đồng bộ và trạng thái tồn kho.
- RecommendationProvider: hiện FALLBACK, không score/cá nhân hóa, không diễn giải nhu cầu tự do; thay provider khi hợp đồng AI được chốt.
- ChatProvider: trả lời theo kịch bản, có nhãn rõ ràng. Không gọi nhà cung cấp AI, không cần API key.
- Events: lưu bền vững trong app.events; chưa có worker gửi DE. synced_at chỉ được cập nhật sau xác nhận ingest ở bước tích hợp.
- Không có endpoint nhà bán gửi giá hoặc tự đăng ký SELLER.
