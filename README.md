# Smart Store Web

Trạng thái đối chiếu code/tài liệu: **05/11/2026**.

Website tìm kiếm sản phẩm, so sánh giá cùng biến thể, gợi ý theo nhu cầu và chuyển sang nhà cung cấp. Backend Spring Boot đã nối PostgreSQL với dữ liệu mẫu; không có tài khoản nhà bán, duyệt giá, đặt hàng hay thanh toán.

## Chạy local

Yêu cầu Java 21 và PostgreSQL 14+; Docker là một cách chạy database. Maven Wrapper có sẵn.

```sh
docker compose up -d postgres
./mvnw spring-boot:run
```

Mở http://localhost:8080. Profile mặc định `dev` tạo bảng bằng Flyway và nạp catalog mẫu. Không cần API key AI. `.env` được Docker Compose đọc; Spring Boot không tự đọc file này. Khi đổi DB, truyền biến môi trường vào tiến trình Java:

```sh
DB_URL=jdbc:postgresql://localhost:5432/smart_store \
DB_USERNAME=smart_store DB_PASSWORD=smart_store_dev \
SPRING_PROFILES_ACTIVE=dev ./mvnw spring-boot:run
```

Tài khoản chỉ tạo trong `dev`/`test`, nếu chưa tồn tại:

| Vai trò | Email | Mật khẩu local mặc định |
| --- | --- | --- |
| Khách hàng | customer@example.test | DemoCustomer123! |
| Admin | admin@example.test | DemoAdmin123! |

Có thể đổi `DEMO_ADMIN_PASSWORD` / `DEMO_CUSTOMER_PASSWORD` trước lần chạy đầu. Khởi động lại không ghi đè mật khẩu/tài khoản cũ. Không dùng mật khẩu mẫu ở môi trường công khai.

Bộ mẫu: **8 danh mục, 14 sản phẩm, 19 biến thể, 6 nhà cung cấp, 114 chào bán, 228 mốc lịch sử giá**. Laptop có hai cấu hình để kiểm tra so sánh đúng biến thể. Có hàng còn, sắp hết, hết và chưa biết; giá có thể NULL. Giá/tình trạng là giả lập. Link mua dùng `https://example.com/...`, không phải URL bán hàng thực. Đã xác nhận NVT là Thuận Computer; tên hiển thị là Thuận Computer, giữ mã nguồn `nvt` để bảo toàn tham chiếu.

## Đã chạy được

- Đăng ký, đăng nhập/đăng xuất theo phiên; mật khẩu BCrypt, CSRF, CUSTOMER/ADMIN; khóa/đổi quyền có hiệu lực với phiên đang mở.
- Catalog từ PostgreSQL; tìm kiếm không dấu, lọc/sắp xếp, chọn biến thể, so sánh giá, lịch sử giá, chuyển tới URL đã lưu.
- Giỏ theo tài khoản trong database; sửa/xóa số lượng nhu cầu 1–99, không giữ tồn kho. Không có giỏ khách hoặc merge giỏ ẩn danh.
- Hồ sơ và tùy chọn ngừng tracking; 7 loại sự kiện, UUID giữ nguyên khi gửi lại, lịch sử theo tài khoản.
- Gợi ý bằng bộ lọc danh mục/ngân sách/brand/ram/storage; lưu đầu vào, kết quả và giá tại thời điểm đề xuất. Trả `FALLBACK`, `score=null`, `personalized=false`.
- Chat trả lời theo kịch bản qua provider; lưu hội thoại/tin nhắn/thẻ sản phẩm và tiếp tục hội thoại theo chủ sở hữu.
- Admin xem thống kê, quản lý role/status tài khoản và kiểm tra thời điểm crawl/đồng bộ.

Chưa nối Gold, chưa gửi events sang DE (`synced_at` vẫn NULL), chưa có AI thật/cá nhân hóa. Bộ lọc chưa diễn giải `needsText`; trường này chỉ được lưu. Session lưu trong bộ nhớ ứng dụng, hết hạn sau 30 phút; khởi động lại cần đăng nhập, dữ liệu cá nhân trong DB vẫn còn. Catalog hiện dùng truy vấn đơn giản cho bộ mẫu; cần tối ưu truy vấn/phân trang trước khi nạp dữ liệu lớn.

## Kiểm thử

Chạy trên **database riêng**, không trỏ vào database có dữ liệu cần giữ. Compose chỉ tạo smart_store; cần tạo smart_store_test trước khi chạy Maven tests. Tests tạo tài khoản và dữ liệu nghiệp vụ để kiểm tra ownership/persistence.

Với container Compose đã chạy, tạo DB kiểm thử một lần:

```sh
docker compose exec postgres createdb -U smart_store smart_store_test
```

```sh
TEST_DB_URL=jdbc:postgresql://localhost:5432/smart_store_test \
TEST_DB_USERNAME=smart_store TEST_DB_PASSWORD=smart_store_dev \
./mvnw test
python3 scripts/check-schema.py
npm ci        # lần đầu: cài ESLint, Prettier, jsdom (cần Node.js 20+)
npm run check # định dạng + lint + test JavaScript
```

### JavaScript phía trình duyệt

| Lệnh | Việc làm |
| --- | --- |
| `npm run lint` | ESLint: bắt lỗi (biến chưa khai báo, so sánh `==`, race condition sau `await`...), cấu hình ở `eslint.config.mjs` |
| `npm run format` | Prettier: định dạng lại `static/js` và `src/test/js` theo `.prettierrc.json` |
| `npm run format:check` | Chỉ kiểm tra định dạng, không sửa file |
| `npm test` | Chạy `src/test/js/*.test.cjs`; các script thật được nạp vào DOM giả (jsdom, `browser.cjs`) với server giả |
| `npm run check` | Chạy cả ba bước trên, dùng trước khi commit |

Test hiện có: định dạng tiền và CSRF (`api`), giỏ hàng (`cart`), chatbot (`chatbot`), hàng đợi ghi nhận hành vi (`tracking`).

### Định dạng Java

Code Java theo [palantir-java-format](https://github.com/palantir/palantir-java-format) qua Spotless (cấu hình trong `pom.xml`). `./mvnw spotless:apply` định dạng lại toàn bộ; `./mvnw verify` (và `scripts/test-backend.sh`) báo lỗi nếu có file chưa định dạng.

Nếu máy có bộ công cụ PostgreSQL local (`initdb`, `pg_ctl`, `createdb`), lệnh sau tự tạo database tạm, chạy test rồi dừng server:

```sh
./scripts/test-backend.sh
```

Có thể đặt `PG_BINDIR`, `TEST_PG_PORT`, `MAVEN_REPO_LOCAL` nếu cần. Thư mục tạm được in ra và giữ lại để xem log; script không xóa database có sẵn.

## Migration và môi trường thật

`V1__init_schema.sql` thay bản nháp chưa bật Flyway trước đây. **Từ lúc bắt đầu dùng Flyway, không sửa migration đã áp dụng**; thay đổi tiếp theo phải có migration mới. V2 dành cho seed và V3 cập nhật tên Thuận Computer ở dev/test nên migration chung tiếp theo dùng số chưa trùng, từ V4. Nếu đã tự chạy DDL cũ trước đó, dùng database local mới hoặc lập migration chuyển đổi riêng; không tự reset/baseline database cũ.

`db/dev/V2__sample_catalog.sql` chỉ nạp ở dev/test. Production chỉ đọc `db/migration`; không chuyển database đã nạp seed dev sang production. Chỉ bật profile `prod` khi triển khai thật, không bật kèm dev/test. Profile này yêu cầu DB_URL/DB_USERNAME/DB_PASSWORD, cookie Secure và không tạo tài khoản mẫu. Provision Admin thật qua quy trình vận hành riêng; chưa có luồng bootstrap Admin production. Trước khi mở công khai cần phân quyền DB riêng cho migration/pipeline/web, giới hạn tốc độ đăng nhập và chốt triển khai session nếu chạy nhiều instance.

## Kết nối Supabase và nạp dữ liệu thật

Dữ liệu mẫu chỉ nằm ở `src/main/resources/db/dev/` (catalog) và `config/DemoAccounts.java` (2 tài khoản demo); cả hai chỉ chạy ở profile `dev`/`test`. Với Supabase **luôn chạy profile `prod`**. Profile `dev` tự dừng nếu database (`SUPABASE_DB_URL` hoặc `DB_URL`) không phải localhost (`DevDatabaseGuard`), để catalog mẫu và tài khoản demo mật khẩu công khai không lọt vào database dùng chung.

1. **Lấy chuỗi kết nối.** Supabase → project → **Connect** → **Session pooler** (chạy được trên mạng IPv4). Không dùng *Transaction pooler* (cổng 6543) cho web/Flyway; kết nối trực tiếp `db.<ref>.supabase.co` chỉ có IPv6 nếu chưa bật add-on IPv4.
2. **Chạy web một lần để Flyway tạo bảng.** Không tự chạy `V1__init_schema.sql` trong SQL Editor: Flyway sẽ không biết và chạy V1 lần nữa rồi báo lỗi.

   ```sh
   SPRING_PROFILES_ACTIVE=prod \
   SUPABASE_DB_URL='jdbc:postgresql://<host-session-pooler>:5432/postgres?sslmode=require' \
   SUPABASE_DB_USERNAME='postgres.<project-ref>' SUPABASE_DB_PASSWORD='<mật khẩu database>' \
   ./mvnw spring-boot:run
   ```

   `SUPABASE_DB_*` được ưu tiên hơn `DB_*` (tên dùng cho Docker local); mẫu có trong `.env.example`.

   Kết quả: schema `serving` (catalog, đang rỗng), schema `app` (dữ liệu do web ghi) và `public.flyway_schema_history` chỉ có V1. Mật khẩu chỉ đặt trong biến môi trường, không ghi vào file được commit. Profile `prod` đặt cookie Secure; khi chạy thử ở http://localhost hãy dùng Chrome.
3. **Nạp dữ liệu thật vào `serving`** (pipeline, dbt, Spark JDBC hoặc SQL Editor) theo thứ tự khóa ngoại: `categories` → `suppliers` → `products` → `product_variants` → `offers` → `price_history`. Không ghi vào `app`, không nạp dữ liệu bằng migration Flyway. Cột và ràng buộc xem [gold-data-requirements.md](docs/gold-data-requirements.md) và V1. Để giao diện hiển thị đúng:
   - `categories.id` nên dùng mã có icon sẵn: `laptop`, `pc`, `monitor`, `ram`, `ssd`, `cpu`, `gpu`, `printer` (mã khác vẫn chạy nhưng không có icon); trang chủ có link cố định tới `monitor` và `printer`.
   - `product_variants.specs` là JSON object; bộ lọc đề xuất đọc khóa `ram` và `storage` (ví dụ `"16GB"`).
   - `offers.availability` chỉ nhận `IN_STOCK`/`LOW_STOCK`/`OUT_OF_STOCK`/`UNKNOWN`; giá chưa biết để NULL, đã biết phải > 0; `source_url` phải là https.
4. **Tạo admin đầu tiên.** Profile `prod` không có tài khoản demo: đăng ký ở `/register`, rồi chạy trong SQL Editor `UPDATE app.users SET role='ADMIN' WHERE email='<email vừa đăng ký>';`.
5. **Cảnh báo bảo mật của Supabase.** Security Advisor sẽ báo `public.flyway_schema_history` chưa bật RLS vì schema `public` được Data API mở. Web không dùng Data API, chỉ cần chạy `ALTER TABLE public.flyway_schema_history ENABLE ROW LEVEL SECURITY;`. Schema `serving`/`app` không mở qua API trừ khi tự thêm trong cài đặt.

Nếu lỡ chạy dữ liệu mẫu trên Supabase bằng cách khác, hãy tạo lại database: Flyway ở `prod` sẽ báo lỗi khi thấy V2/V3 trong lịch sử.

## Tài liệu và cấu trúc

- [Tổng kết công việc đã làm và chức năng project](docs/project-summary.md).
- [Kiến trúc](docs/architecture.md), [API](docs/api-contracts.md), [tracking](docs/tracking-events.md).
- [Database](docs/database.md), [hợp đồng Gold đang chốt](docs/gold-data-requirements.md).
- [Use case](docs/diagrams/use-case-final.drawio), [ERD Chen](docs/diagrams/erd-chen-final.drawio), [schema](docs/diagrams/schema-decimal.drawio).
- [Đối chiếu use case → dữ liệu](docs/diagram-data-mapping.md), [quyết định thiết kế](docs/diagram-review.md).

Đọc [bảng đối chiếu 25 use case](docs/diagram-data-mapping.md) để biết chức năng nào đã chạy, đang dùng mẫu hoặc còn chờ. `api-contracts.md` mô tả hành vi code hiện tại; `gold-data-requirements.md` là hợp đồng còn cần thống nhất với DE/AI. Các bản vẽ thể hiện phạm vi đích của đồ án, không phải xác nhận mọi tích hợp đã hoàn thành.

Java theo MVC, chia theo chức năng `user`, `product`, `cart`, `tracking`, `recommendation`, `chatbot`, `admin`; mỗi chức năng gồm `controller/` (nhận request), `service/` (nghiệp vụ), `repository/` (SQL), `dto/` (dữ liệu vào/ra), xem [docs/architecture.md](docs/architecture.md). `common` chứa JSON/lỗi dùng chung, `config` chứa bảo mật và cấu hình. Thymeleaf ở `templates`, JavaScript/CSS ở `static`. JDBC dùng SQL tham số hóa; không có Hibernate tự sửa schema. `RecommendationProvider` và `ChatProvider` là điểm thay thế khi nối service thật.

Đã bỏ `DemoCatalog` in-memory, trang kết quả đề xuất cũ dùng điểm gán sẵn và test giỏ localStorage; chức năng tương ứng chuyển sang database/API và kiểm thử tích hợp. Các tài liệu và ba sơ đồ hiện hành được giữ vì vẫn cần cho đồ án.
