# Kiến trúc Smart Store Web

Đối chiếu code và cấu hình ngày **05/11/2026**.

Backend hiện chạy trên Java 21, Spring Boot 3.5, Spring MVC/Thymeleaf, Spring Security, JDBC, Flyway và PostgreSQL 14+ (Compose dùng 16.6; lượt kiểm thử local dùng 14.19). SQL, API và giao diện đã nối với dữ liệu mẫu; Gold và AI là tích hợp đang chờ.

```text
Trình duyệt ──HTML / JSON + session + CSRF──> Spring Boot
                                               │
                         ┌─────────────────────┼──────────────────────┐
                         ↓                     ↓                      ↓
                    serving.*                app.*           Provider gợi ý/chat
                  catalog đọc         dữ liệu cá nhân ghi      bộ lọc/kịch bản
                         ↑                     │
                  seed dev/test                └── events chờ gửi DE
                  Gold: chưa nối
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
| `product` | Catalog, cấu hình, offers, lịch sử giá, URL chuyển trang; không ghi catalog từ API web. |
| `user`, `config` | BCrypt, đăng nhập form qua API, session, CSRF, role/status được đọc lại mỗi request. |
| `cart` | Giỏ tài khoản, khóa dòng giỏ khi upsert, số lượng nhu cầu; không suy ra tồn kho số lượng. |
| `tracking` | Kiểm tra batch, đối chiếu product–offer, gắn user từ phiên, chống trùng bằng UUID. |
| `recommendation` | Lọc theo danh mục/ngân sách/bộ lọc; gọi provider ngoài transaction rồi lưu request/result trong một transaction. Provider chưa nối AI. |
| `chatbot` | Kiểm tra chủ sở hữu; lưu tin khách, gọi provider ngoài transaction, rồi lưu trả lời (khóa hội thoại khi ghi để đảm bảo sequence_no). Chỉ gắn thẻ cho mã sản phẩm đang bán. |
| `admin` | Thống kê, quản lý quyền/trạng thái tài khoản, kiểm tra độ mới catalog. Không chỉnh giá. |
| `common` | Định dạng lỗi API, `ApiException`, JSON, định dạng tiền/tìm kiếm, khóa phiên. |

`ArchitectureTest` kiểm tra quy ước này mỗi lần `./mvnw verify`: chỉ repository dùng JdbcTemplate, controller không gọi thẳng repository, service không đọc HttpSession/request, mọi lớp nằm đúng thư mục lớp, không import `*`.

SQL dùng tham số; Flyway là nguồn DDL duy nhất. DTO catalog được dùng chung cho JSON và Thymeleaf. JSON giữ nguyên hợp đồng cũ: một số response (lịch sử đề xuất, hội thoại, admin) dùng khóa snake_case qua `@JsonNaming`. Truy vấn catalog hiện ưu tiên rõ ràng cho bộ mẫu, có nhiều truy vấn theo sản phẩm; cần thay bằng truy vấn gộp/phân trang SQL khi dữ liệu tăng.

## Phiên và quyền

Session JSESSIONID ở bộ nhớ ứng dụng; cookie HttpOnly, SameSite=Lax, Secure ở prod. Tất cả thao tác ghi, kể cả login và register, cần CSRF. Trang HTML riêng tư chuyển tới `/login`; API trả 401. Account ID lấy từ phiên, không nhận userId/role từ body đăng ký hoặc API cá nhân. Khóa hoặc hạ quyền được áp dụng cho phiên đang dùng. Phiên mất khi restart; dữ liệu nghiệp vụ vẫn lưu DB.

Quy tắc đọc/ghi hiện được thực hiện trong code, chưa cưỡng chế bằng credential riêng: `serving` chỉ được runtime đọc; seed dev/test mô phỏng dữ liệu đầu ra pipeline. Ở local, cùng một tài khoản DB chạy Flyway và ứng dụng. Khi triển khai thật phải tách credential migration/pipeline/runtime và cấp SELECT cho runtime trên serving. Chưa cấu hình RLS/Data API Supabase; không đưa password database vào frontend.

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
