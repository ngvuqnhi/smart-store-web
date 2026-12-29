# Smart Store Web

Website tìm kiếm sản phẩm công nghệ, so sánh giá cùng cấu hình giữa các nhà bán, hỏi trợ lý AI và chuyển người dùng sang trang nhà bán để mua. Catalog do pipeline của nhóm dữ liệu ghi vào database dùng chung; web đọc catalog và lưu dữ liệu của mình (tài khoản, giỏ, yêu thích, lịch sử, hội thoại) trong schema `app`.

Chức năng và phạm vi: [docs/project-summary.md](docs/project-summary.md).

**Công nghệ:** Java 21, Spring Boot 3.5 (MVC, Thymeleaf, Security), JDBC, Flyway, PostgreSQL 14+; JavaScript thuần phía trình duyệt.

## Chạy trên máy

Yêu cầu Java 21 và PostgreSQL 14+ (hoặc Docker). Maven Wrapper có sẵn.

```sh
docker compose up -d postgres
./mvnw spring-boot:run
```

Mở http://localhost:8080. Profile mặc định `dev` tạo bảng bằng Flyway và nạp catalog mẫu (`db/dev`); không cần khóa API nào.

Để chạy theo cấu hình trong `.env` (không commit file này), dùng:

```sh
./run.sh        # macOS/Linux
.\run.ps1       # Windows PowerShell
```

Profile `dev` đọc `DB_*` (PostgreSQL trên máy), profile `prod` đọc `SHARED_DB_*` (database dùng chung); đổi `SPRING_PROFILES_ACTIVE` để chuyển. Xem mẫu ở `.env.example`.

Tài khoản thử (bật sẵn ở `dev`/test, `config/DemoAccounts.java`):

| Vai trò | Email | Mật khẩu mặc định ở máy |
| --- | --- | --- |
| Khách hàng | customer@example.test | DemoCustomer123! |
| Admin | admin@example.test | DemoAdmin123! |

Mỗi lần khởi động, hai tài khoản được đặt lại đúng vai trò, trạng thái và mật khẩu đang cấu hình.

**Xác thực tài khoản.** Email và SMS chưa gửi thật: mã được ghi vào log và, khi `VERIFICATION_REVEAL_CODE=true` (mặc định ở `dev`, `local`, test), hiện ngay trên trang. Khi nối dịch vụ gửi thật (thay bean `CodeSender`) phải tắt biến này.

## Database dùng chung (Neon)

Project Neon "IT Advisor", nhánh `develop`. Web dùng database `web_app` với role `webui_app`; database `serving-db` thuộc nhóm AI.

1. **Chuỗi kết nối.** Neon → nhánh `develop` → Connect → database `web_app`, role `webui_app`, **tắt Connection pooling** (Flyway cần advisory lock, pooler không hỗ trợ). Điền vào `.env`:

   ```dotenv
   SPRING_PROFILES_ACTIVE=prod,local
   SHARED_DB_URL=jdbc:postgresql://<host nhánh develop>/web_app?sslmode=require
   SHARED_DB_USERNAME=webui_app
   SHARED_DB_PASSWORD=<mật khẩu>
   ```

2. **Tài khoản thử trên database chung.** Thêm `DEMO_ACCOUNTS=true`, `DEMO_ADMIN_PASSWORD`, `DEMO_CUSTOMER_PASSWORD` với mật khẩu riêng (8–72 ký tự); web từ chối khởi động nếu dùng mật khẩu mặc định ở trên. Bỏ biến này trước khi mở web công khai.
3. **Chạy** `./run.sh`. Flyway chỉ tạo/sửa schema `app`, không đụng catalog `public`. Không tự chạy file migration trong SQL Editor.
4. **Chép dữ liệu sang database mới** (khi cần): `scripts/copy-database.sh` chép `public`, `app` từ nguồn (chỉ đọc) sang đích còn trống rồi đối chiếu số dòng, index, ràng buộc và sequence. Cần `pg_dump` cùng phiên bản với đích; nhập mật khẩu bằng `read -rs`:

   ```sh
   read -rs SOURCE_PASSWORD; read -rs TARGET_PASSWORD; export SOURCE_PASSWORD TARGET_PASSWORD
   SOURCE_URL='postgresql://<user>@<host>/<db>?sslmode=require' \
   TARGET_URL='postgresql://webui_app@<host nhánh develop>/web_app?sslmode=require' \
   scripts/copy-database.sh
   ```

Profile `dev` tự dừng nếu `DB_URL` không phải database trên máy (`DevDatabaseGuard`), để dữ liệu mẫu không lọt vào database chung. Profile `local` chỉ dùng khi truy cập qua HTTP localhost; khi triển khai thật chỉ dùng `prod`. Trạng thái cập nhật catalog trên Neon xem [docs/database.md](docs/database.md#môi-trường).

## Kiểm thử

Kiểm thử chạy trên một **database riêng**, không trỏ vào database có dữ liệu cần giữ.

```sh
docker compose exec postgres createdb -U smart_store smart_store_test   # một lần

TEST_DB_URL=jdbc:postgresql://localhost:5432/smart_store_test \
TEST_DB_USERNAME=smart_store TEST_DB_PASSWORD=smart_store_dev \
./mvnw verify                 # test Java, luật kiến trúc, kiểm tra định dạng (Spotless)

python3 scripts/check-schema.py   # sơ đồ schema khớp migration
npm ci                            # lần đầu (Node.js 20+)
npm run check                     # Prettier, ESLint, test JavaScript (jsdom)
```

Nếu máy có bộ công cụ PostgreSQL (`initdb`, `pg_ctl`), `./scripts/test-backend.sh` tự tạo database tạm, chạy toàn bộ các bước trên rồi dừng server. GitHub Actions chạy toàn bộ các bước trên mỗi lần push.

Định dạng: Java theo palantir-java-format (`./mvnw spotless:apply`), JavaScript theo Prettier (`npm run format`).

## Migration

- `src/main/resources/db/migration` chạy ở mọi môi trường: `V1` (schema `app`), `V6` (xác thực tài khoản), `V7` (hồ sơ sở thích), `V8` (sản phẩm yêu thích), `V9` (chi tiết câu trả lời AI), `V10` (xóa bảng đề xuất), `V11` (xóa schema `serving` cũ), `V12` (xóa bảng thẻ sản phẩm chat cũ), `V13` (phiên AI của hội thoại). Thay đổi tiếp theo dùng **V14**.
- Không sửa migration đã áp dụng.
- `src/main/resources/db/dev` (V2–V5_4) chỉ chạy ở dev/test để nạp catalog mẫu; không chuyển database đã nạp dữ liệu mẫu sang production.

## Tài liệu

| Tài liệu | Nội dung |
| --- | --- |
| [project-summary.md](docs/project-summary.md) | Phạm vi, quy tắc nghiệp vụ, chức năng, luồng sử dụng, việc còn lại |
| [architecture.md](docs/architecture.md) | Cấu trúc mã nguồn, cách đọc catalog, phiên và điều hướng, script trình duyệt |
| [database.md](docs/database.md) | Schema `public` và `app`, quy ước dữ liệu, migration |
| [api-contracts.md](docs/api-contracts.md) | Route, quyền, request/response, giới hạn |
| [tracking-events.md](docs/tracking-events.md) | Sự kiện hành vi, gửi lại, tạm dừng ghi nhận |
| [diagrams.md](docs/diagrams.md) | Use case, ERD Chen, schema và đối chiếu use case → dữ liệu |
| [gold-data-requirements.md](docs/gold-data-requirements.md) | Giả định về dữ liệu catalog và yêu cầu với nhóm dữ liệu |

Sơ đồ draw.io: [use case](docs/diagrams/use-case-final.drawio), [ERD Chen](docs/diagrams/erd-chen-final.drawio), [schema](docs/diagrams/schema-decimal.drawio). Sau khi sửa sơ đồ, chạy `./scripts/export-diagram-previews.sh` để xuất lại ảnh xem trước.
