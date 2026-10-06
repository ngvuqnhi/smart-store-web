# Mô hình dữ liệu

Trạng thái: **thiết kế dự kiến**. `pom.xml` hiện chưa có JPA/Flyway/driver, và `DemoCatalog` giữ toàn bộ dữ liệu trong bộ nhớ. DDL tương ứng nằm ở [`src/main/resources/db/migration/V1__init_schema.sql`](../src/main/resources/db/migration/V1__init_schema.sql) và chưa được chạy tự động.

Hệ quản trị dự kiến: **PostgreSQL 16**.

## Quan hệ chính

```text
categories 1──n products 1──n offers n──1 suppliers
                  │             │
           product_specs        └──n cart_items n──1 carts n──0..1 users
                                              recommendation_results n──1 recommendation_requests
                                                                events n──0..1 users
```

## Các bảng

| Bảng | Vai trò | Ghi chú |
| --- | --- | --- |
| `categories` | 8 danh mục | khóa chính là slug (`laptop`), `icon` trùng id symbol trong `icons.svg` |
| `suppliers` | nhà cung cấp | `rating` 0–5, `active` để ẩn khỏi trang mà không xóa dữ liệu |
| `products` | sản phẩm chuẩn hóa | một sản phẩm thuộc một danh mục |
| `product_specs` | thông số dạng danh sách | giữ `position` vì thứ tự hiển thị có ý nghĩa |
| `offers` | **chào bán**: giá/tồn kho của một nhà cung cấp cho một sản phẩm | `UNIQUE (product_id, supplier_id)` |
| `users` | tài khoản | `password_hash` BCrypt, `role` CUSTOMER/ADMIN, `tracking_opt_out` |
| `carts`, `cart_items` | giỏ nhu cầu | khóa theo `offer_id`, `quantity` 1–99 |
| `events` | hành vi người dùng | `payload` JSONB, khớp [tracking-events.md](tracking-events.md) |
| `recommendation_requests`, `recommendation_results` | log yêu cầu và kết quả đề xuất | để đối chiếu về sau với mô hình của DE |

## Quyết định thiết kế

**Sản phẩm tách khỏi chào bán.** Giá và tồn kho thuộc `offers`, không thuộc `products`. Đây là điều kiện để so sánh nhà cung cấp cho cùng một sản phẩm — cũng là cách `DemoCatalog` đang mô hình hóa.

**Tiền là `BIGINT` VND.** Không dùng `NUMERIC` hay số thực: giá luôn là số nguyên đồng, tránh sai số khi tính tổng giỏ.

**Khóa chính dạng slug cho catalog.** `products.id = 'dell-latitude-7420'` để URL đẹp và ổn định (`/products/dell-latitude-7420`), khớp dữ liệu mẫu hiện tại. `offers.id` theo quy ước `<product_id>-<supplier_id>`, chính là giá trị `data-add-cart` mà `cart.js` đang lưu — nhờ vậy giỏ trong `localStorage` vẫn dùng được sau khi có database.

**UUID cho dữ liệu người dùng.** `users`, `carts` dùng UUID để không lộ số lượng bản ghi và dễ ghép dữ liệu giữa các hệ thống.

**`events` nằm cùng database giao dịch chỉ là chặng tạm.** Bảng này là vùng đệm trước khi đẩy sang lakehouse; không truy vấn phân tích trực tiếp trên đó. Nếu lượng ghi lớn, chuyển sang partition theo tháng hoặc ghi thẳng vào message queue.

**Giỏ của khách chưa đăng nhập.** `carts.anon_key` lưu khóa sinh ở trình duyệt, có unique index từng phần. Khi khách đăng nhập, gộp giỏ qua `POST /api/v1/cart/merge`.

## Index đã tính

- `idx_offers_product_price (product_id, price)` — phục vụ truy vấn "chào bán rẻ nhất còn hàng" của một sản phẩm.
- `idx_offers_supplier` — trang chi tiết nhà cung cấp liệt kê chào bán của họ.
- `idx_products_category` — lọc theo danh mục.
- `idx_events_type_time`, `idx_events_session` — tổng hợp theo loại sự kiện và dựng lại phiên.

Tìm kiếm bỏ dấu hiện làm trong Java (`Normalizer` + `LOWER`). Khi chuyển sang database, dùng `unaccent` + `pg_trgm` và thêm index GIN trên biểu thức `unaccent(lower(name))`; đây sẽ là migration V2, không sửa V1.

## Khi bật migration

1. Thêm `spring-boot-starter-data-jpa`, `org.postgresql:postgresql`, `flyway-core` và `flyway-database-postgresql` vào `pom.xml`.
2. Cấu hình kết nối trong `application.yml` qua `SUPABASE_DB_URL`, `SUPABASE_DB_USERNAME` và `SUPABASE_DB_PASSWORD` theo `.env.example` — không commit thông tin kết nối. Có thể dùng `DB_URL`, `DB_USERNAME` và `DB_PASSWORD` làm tên dự phòng.
3. Đặt `spring.jpa.hibernate.ddl-auto: validate` để Flyway là nguồn duy nhất tạo bảng.
4. `V1` yêu cầu `gen_random_uuid()`; trên PostgreSQL 13+ hàm này có sẵn, bản cũ hơn cần `CREATE EXTENSION pgcrypto`.
5. Dữ liệu mẫu hiện tại có thể dùng làm seed cho môi trường dev, đặt trong `V2__seed_demo_data.sql` thay vì trộn vào V1.
