# Smart Store Web

Trạng thái đối chiếu code/tài liệu: **01/12/2026**.

Website tìm kiếm sản phẩm, so sánh giá cùng cấu hình giữa các nhà bán, gợi ý theo nhu cầu và chuyển sang nhà cung cấp. Production đọc trực tiếp catalog trên database dùng chung của nhóm (Neon, nhánh `develop`, database `web_app`; chuyển từ Supabase ngày 24/11) trong schema `public`: mỗi trang nhà bán là một sản phẩm với một `product_listings` (chào bán), các sản phẩm cùng model gom bằng `product_group_key`.

## Chạy local

Yêu cầu Java 21 và PostgreSQL 14+; Docker là một cách chạy database. Maven Wrapper có sẵn.

```sh
docker compose up -d postgres
./mvnw spring-boot:run
```

Mở http://localhost:8080. Profile mặc định `dev` tạo bảng bằng Flyway và nạp catalog mẫu. Không cần API key AI. Spring Boot không tự đọc `.env`; dùng script sau để nạp `.env` rồi chạy với profile và database đã cấu hình trong đó:

```sh
./run.sh        # macOS/Linux
.\run.ps1       # Windows (PowerShell)
```

Hai script không in mật khẩu ra màn hình và đọc `.env` theo cùng cách (bỏ dòng trống/chú thích, bỏ dấu nháy quanh giá trị). Không commit `.env`; file này đã bị gitignore. Để chạy với database dùng chung (Neon, nhánh `develop`, database `web_app`), `.env` cần:

```dotenv
SPRING_PROFILES_ACTIVE=prod,local
SHARED_DB_URL=jdbc:postgresql://<host của nhánh develop>/web_app?sslmode=require
SHARED_DB_USERNAME=webui_app
SHARED_DB_PASSWORD=<mật khẩu của webui_app>
```

**Xác thực tài khoản.** Đăng ký cần email và số điện thoại; người dùng chọn nhận mã qua email hoặc SMS, nhập đúng mã của một trong hai mới đăng nhập được (kênh còn lại xác thực sau ở trang cá nhân). Quên mật khẩu gửi mã tới kênh đã xác thực. Email và SMS **chưa gửi thật**: mã được ghi vào log (`[SMS/Email giả lập]`) và, khi `VERIFICATION_REVEAL_CODE=true`, hiện ngay trên trang. Mặc định bật ở `dev`, `local` và test, tắt ở `prod` thuần. Khi nối dịch vụ gửi thật (thay bean `CodeSender`) phải tắt biến này.

Profile `dev` chỉ đọc `DB_*` (PostgreSQL local), profile `prod` chỉ đọc `SHARED_DB_*`, nên `.env` giữ được cả hai, chỉ cần đổi `SPRING_PROFILES_ACTIVE`. Profile `local` chỉ phù hợp khi truy cập bằng HTTP localhost; khi triển khai thật chỉ dùng `prod`. Nếu muốn truyền biến trực tiếp, dùng:

```sh
DB_URL=jdbc:postgresql://localhost:5432/smart_store \
DB_USERNAME=smart_store DB_PASSWORD=smart_store_dev \
SPRING_PROFILES_ACTIVE=dev ./mvnw spring-boot:run
```

Hai tài khoản thử cố định (`config/DemoAccounts.java`), bật sẵn ở `dev`/`test`:

| Vai trò | Email | Mật khẩu local mặc định |
| --- | --- | --- |
| Khách hàng | customer@example.test | DemoCustomer123! |
| Admin | admin@example.test | DemoAdmin123! |

Mỗi lần khởi động, hai tài khoản được đưa về đúng vai trò, trạng thái hoạt động và mật khẩu đang cấu hình (`DEMO_ADMIN_PASSWORD` / `DEMO_CUSTOMER_PASSWORD`), nên lỡ khóa hay đổi quyền khi thử thì khởi động lại là về như cũ. Trên database dùng chung cần bật riêng và dùng mật khẩu khác, xem bước 5 của mục Kết nối database dùng chung.

Bộ mẫu dev/test (`db/dev`, chỉ chạy trên máy): **8 danh mục, 14 sản phẩm gốc với 19 cấu hình (mỗi cấu hình thành một sản phẩm trong bản sao `public`), 6 nhà cung cấp, 114 chào bán, 228 mốc lịch sử giá**, cộng các ca mô phỏng dữ liệu thật (V5_1–V5_4: trạng thái danh mục, nhóm cùng model, thông số dạng mã, tin trùng tên). Laptop có hai cấu hình để kiểm tra không gộp nhầm cấu hình. Có hàng còn, sắp hết, hết và chưa biết; giá có thể NULL. Giá/tình trạng là giả lập. Link mua dùng `https://example.com/...`, không phải URL bán hàng thực. Đã xác nhận NVT là Thuận Computer; tên hiển thị là Thuận Computer, giữ mã nguồn `nvt` để bảo toàn tham chiếu.

## Đã chạy được

- Đăng ký, đăng nhập/đăng xuất theo phiên; mật khẩu BCrypt, CSRF, CUSTOMER/ADMIN; khóa/đổi quyền có hiệu lực với phiên đang mở.
- Catalog thật từ database dùng chung (chỉ mục trong bộ nhớ, làm mới 10 phút); tìm kiếm không dấu, lọc/sắp xếp/phân trang (sắp theo đúng giá trên thẻ), mỗi model cùng cấu hình một thẻ, so sánh giá cùng cấu hình (mỗi nhà bán một dòng; tách khi RAM/ổ cứng/CPU khác nhau), lịch sử giá có biểu đồ, chuyển tới trang nhà bán. Sắp hết hàng tính là còn hàng.
- Giỏ theo tài khoản trong database; sửa/xóa số lượng nhu cầu 1–99 (gửi lần lượt), không giữ tồn kho. Món hết hàng hoặc tin đã rời catalog nằm ở mục "Sản phẩm không khả dụng" cuối giỏ, không tính vào tổng. Không có giỏ khách hoặc merge giỏ ẩn danh.
- Hồ sơ, đổi email và mật khẩu (cần mật khẩu hiện tại), tùy chọn ngừng tracking; 7 loại sự kiện, UUID giữ nguyên khi gửi lại, lịch sử theo tài khoản.
- Gợi ý bằng bộ lọc danh mục/ngân sách/brand/ram/storage; lưu đầu vào, kết quả và giá tại thời điểm đề xuất. Trả `FALLBACK`, `score=null`, `personalized=false`.
- Chat trả lời theo kịch bản qua provider; lưu hội thoại/tin nhắn/thẻ sản phẩm và tiếp tục hội thoại theo chủ sở hữu.
- Sản phẩm yêu thích: nút ♡ trên thẻ và trang chi tiết, trang `/favorites` giống danh sách "Đã thích" (sắp xếp, bỏ thích), lưu theo tài khoản.
- So sánh thông số tối đa 3 sản phẩm cùng danh mục, như các web bán đồ điện tử: đánh dấu "So sánh" ở thẻ, trang chi tiết hoặc Yêu thích; thanh so sánh cuối màn hình có ô "+ Thêm sản phẩm" để tìm và thêm ngay; trang `/compare` ("So sánh A vs B") bày thông số theo nhóm (CPU, RAM, lưu trữ, màn hình, pin, kết nối...), giữ hàng tên sản phẩm khi cuộn, tô dòng khác nhau, "Chỉ xem điểm khác biệt".
- Khảo sát sở thích 4 câu (lĩnh vực, danh mục, thương hiệu, ngân sách) dạng chọn thẻ: bắt buộc một lần sau khi tạo tài khoản (`/onboarding`), sửa ở trang cá nhân (`/profile/preferences`). Danh mục và thương hiệu lấy từ catalog. Máy chủ AI đọc hồ sơ qua API nội bộ khi đặt `EXPLICIT_PROFILE_SERVICE_TOKEN` (xem [api-contracts.md](docs/api-contracts.md)).
- Admin xem thống kê, quản lý role/status tài khoản và kiểm tra thời điểm crawl/đồng bộ.

Pipeline của nhóm dữ liệu đã ghi catalog thật; web chưa gửi events sang DE (`synced_at` vẫn NULL), chưa có AI thật/cá nhân hóa. Bộ lọc chưa diễn giải `needsText`; trường này chỉ được lưu. Session lưu trong bộ nhớ ứng dụng, hết hạn sau 30 phút; khởi động lại cần đăng nhập, dữ liệu cá nhân trong DB vẫn còn.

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

`V1__init_schema.sql` thay bản nháp chưa bật Flyway trước đây. **Từ lúc bắt đầu dùng Flyway, không sửa migration đã áp dụng**; thay đổi tiếp theo phải có migration mới. `db/dev` (chỉ dev/test) đã dùng V2–V5_4 cho dữ liệu mẫu nên migration chung thứ hai là **V6** (`V6__account_verification.sql`, 25/11: số điện thoại, thời điểm xác thực, bảng `verification_codes`; tài khoản có sẵn được coi là đã xác thực email); **V7** (`V7__explicit_profiles.sql`, 01/12) thêm bảng `explicit_profiles` cho khảo sát sở thích; **V8** (`V8__favorites.sql`, 01/12) thêm bảng `favorites` cho sản phẩm yêu thích; thay đổi tiếp theo dùng **V9**. Nếu đã tự chạy DDL cũ trước đó, dùng database local mới hoặc lập migration chuyển đổi riêng; không tự reset/baseline database cũ.

`db/dev/V2__sample_catalog.sql` chỉ nạp ở dev/test. Production chỉ đọc `db/migration`; không chuyển database đã nạp seed dev sang production. Chỉ bật profile `prod` khi triển khai thật, không bật kèm dev/test. Profile này yêu cầu SHARED_DB_URL/SHARED_DB_USERNAME/SHARED_DB_PASSWORD, cookie Secure và chỉ tạo tài khoản thử khi đặt `DEMO_ACCOUNTS=true`. Provision Admin thật qua quy trình vận hành riêng; chưa có luồng bootstrap Admin production. Trước khi mở công khai cần phân quyền DB riêng cho migration/pipeline/web, giới hạn tốc độ đăng nhập và chốt triển khai session nếu chạy nhiều instance.

## Kết nối database dùng chung (Neon) và nạp dữ liệu thật

Catalog mẫu chỉ nằm ở `src/main/resources/db/dev/` và chỉ nạp ở profile `dev`/`test`. Với database dùng chung **luôn chạy profile `prod`**. Profile `dev` tự dừng nếu `DB_URL` không phải localhost (`DevDatabaseGuard`), để catalog mẫu không lọt vào database dùng chung.

Project Neon "IT Advisor" chia database theo nhóm. Web chỉ dùng `web_app`; quy ước này chưa được database cưỡng chế, vì mọi role tạo trên console đều thuộc `neon_superuser` (đọc/ghi được mọi bảng).

| Database | Của | Role |
| --- | --- | --- |
| `web_app` | Web: catalog `public` + dữ liệu web `app` | `webui_app` (web chạy và Flyway) |
| `serving-db` | Nhóm AI: `catalog_product`, `catalog_offer`, `catalog_attribute` do pipeline Gold ghi | `gold_sync` ghi, `ai_readonly` đọc |

1. **Lấy chuỗi kết nối.** Neon → project → chọn nhánh `develop` → **Connect** → database `web_app`, role `webui_app`, tắt *Connection pooling*. Mỗi nhánh có host riêng (`ep-…`). Không dùng host có `-pooler` cho web/Flyway: pooler chạy chế độ transaction, không hỗ trợ advisory lock của Flyway, còn web đã có pool Hikari riêng. Neon đưa chuỗi dạng `postgresql://<user>:<mật khẩu>@<host>/<database>?sslmode=require`; tách thành ba biến `SHARED_DB_*` trong `.env` (URL dạng JDBC, không chứa mật khẩu). Không ghi mật khẩu vào `application-prod.yml` hoặc commit `.env`.
2. **Quyền tạo bảng.** `web_app` thuộc `serving-db_owner`, và từ Postgres 15 chỉ chủ database được tạo bảng trong `public`. Chủ database chạy một lần trong SQL Editor (chọn đúng database `web_app`): `GRANT CREATE ON SCHEMA public TO webui_app;`. Đã cấp ngày 24/11.
3. **Chép dữ liệu từ database cũ (Supabase → Neon)** bằng `scripts/copy-database.sh`: chép `public` (catalog, bảng của nhóm AI, pgvector), `app` (kèm lịch sử Flyway) và `serving`; không chép `etl` (schema rỗng của nhóm dữ liệu) và schema hệ thống của Supabase (`auth`, `storage`, `realtime`, `vault`…), Neon không dùng được. Cần `pg_dump` cùng bản với Neon (`brew install postgresql@18`). Script chỉ đọc phía nguồn, dừng nếu đích đã có bảng, rồi đối chiếu số dòng từng bảng và cấu trúc (index, ràng buộc, giá trị sequence, view, function). Trong lúc chép, pipeline và web đang trỏ vào nguồn phải ngừng ghi. Nhập mật khẩu bằng `read -rs` để không lưu vào lịch sử lệnh:

   ```sh
   read -rs SOURCE_PASSWORD; read -rs TARGET_PASSWORD; export SOURCE_PASSWORD TARGET_PASSWORD
   SOURCE_URL='postgresql://<user>@<host>:5432/postgres?sslmode=require' \
   TARGET_URL='postgresql://webui_app@<host nhánh develop>/web_app?sslmode=require' \
   scripts/copy-database.sh
   ```

   Đã chạy ngày 24/11: 29 bảng, số dòng, index, ràng buộc và giá trị sequence khớp Supabase; mọi bảng thuộc `webui_app`. Database mới không chép từ đâu thì chỉ cần chạy web một lần (`./run.sh`) để Flyway tạo schema `app`. Không tự chạy `V1__init_schema.sql` trong SQL Editor: Flyway sẽ không biết và chạy V1 lần nữa rồi báo lỗi. Flyway không tạo, sửa hoặc xóa catalog `public`.
4. **Cập nhật catalog.** Trên Supabase pipeline ghi thẳng vào `public`. Trên Neon, pipeline Gold hiện ghi vào `serving-db` cho nhóm AI, chưa ghi vào `web_app`: catalog của web là bản chép ngày 24/11 (giá mới nhất ghi nhận 01/11) cho tới khi nhóm chốt cách cập nhật. Nếu pipeline ghi vào `web_app.public`, thứ tự là `categories` → `products`/`retailers` → `product_specifications`/`product_listings` → `product_listing_snapshots`; khóa là số bigint (`category_key`, `product_key`, `retailer_key`, `listing_key`), snapshot hiện hành đặt `is_current=true`. Không ghi vào `app`, không xóa dữ liệu public.
5. **Tài khoản thử admin/khách.** Thêm vào `.env` ba dòng `DEMO_ACCOUNTS=true`, `DEMO_ADMIN_PASSWORD=<mật khẩu riêng>`, `DEMO_CUSTOMER_PASSWORD=<mật khẩu riêng>` (8–72 ký tự; web từ chối khởi động nếu dùng mật khẩu mẫu công khai ở trên), rồi chạy `./run.sh`. Có ngay `admin@example.test` (ADMIN) và `customer@example.test` (CUSTOMER); người khác trong nhóm chỉ cần biết mật khẩu, không cần bật biến này. Trước khi mở web công khai: bỏ `DEMO_ACCOUNTS` và dùng một admin thật khóa hai tài khoản thử.
6. **Row Level Security.** 12 bảng `public` chép từ Supabase vẫn bật RLS (Supabase tự bật) nhưng không có policy; `webui_app` là chủ bảng nên không bị chặn. Nếu sau này cấp cho một role không có BYPASSRLS đọc/ghi các bảng này thì phải thêm policy hoặc tắt RLS, nếu không role đó đọc ra 0 dòng.

Nếu lỡ chạy dữ liệu mẫu trên database dùng chung bằng cách khác, hãy tạo lại database (hoặc nhánh Neon): Flyway ở `prod` sẽ báo lỗi khi thấy V2/V3 trong lịch sử.

## Tài liệu và cấu trúc

- [Tổng kết công việc đã làm và chức năng project](docs/project-summary.md).
- [Kiến trúc](docs/architecture.md), [API](docs/api-contracts.md), [tracking](docs/tracking-events.md).
- [Database](docs/database.md), [hợp đồng Gold đang chốt](docs/gold-data-requirements.md).
- [Use case](docs/diagrams/use-case-final.drawio), [ERD Chen](docs/diagrams/erd-chen-final.drawio), [schema](docs/diagrams/schema-decimal.drawio).
- [Đối chiếu use case → dữ liệu](docs/diagram-data-mapping.md), [quyết định thiết kế](docs/diagram-review.md).

Đọc [bảng đối chiếu 28 use case](docs/diagram-data-mapping.md) để biết chức năng nào đã chạy và đang dùng bộ lọc/kịch bản mẫu. `api-contracts.md` mô tả hành vi code hiện tại; `gold-data-requirements.md` là hợp đồng còn cần thống nhất với DE/AI. Từ 25/11 các bản vẽ chỉ thể hiện chức năng đang chạy; AI, cá nhân hóa và gửi sự kiện cho nhóm dữ liệu để tính sau.

Java theo MVC, chia theo chức năng `user`, `product`, `cart`, `tracking`, `recommendation`, `chatbot`, `admin`; mỗi chức năng gồm `controller/` (nhận request), `service/` (nghiệp vụ), `repository/` (SQL), `dto/` (dữ liệu vào/ra), xem [docs/architecture.md](docs/architecture.md). `common` chứa JSON/lỗi dùng chung, `config` chứa bảo mật và cấu hình. Thymeleaf ở `templates`, JavaScript/CSS ở `static`. JDBC dùng SQL tham số hóa; không có Hibernate tự sửa schema. `RecommendationProvider` và `ChatProvider` là điểm thay thế khi nối service thật.

Đã bỏ `DemoCatalog` in-memory, trang kết quả đề xuất cũ dùng điểm gán sẵn và test giỏ localStorage; chức năng tương ứng chuyển sang database/API và kiểm thử tích hợp. Các tài liệu và ba sơ đồ hiện hành được giữ vì vẫn cần cho đồ án.
