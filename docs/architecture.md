# Kiến trúc Smart Store Web

Tài liệu này dành cho thành viên nhóm khi thêm mã nguồn: phần nào đã chạy thật, phần nào còn là thiết kế, và ranh giới giữa web (FE/BE) với hệ thống Data Engineering (DE).

## Trạng thái

| Lớp | Hiện tại | Dự kiến |
| --- | --- | --- |
| Giao diện | Thymeleaf server-side render, CSS/JS thuần, không build step | giữ nguyên hướng này |
| Dữ liệu | `DemoCatalog` in-memory (14 sản phẩm, 3 nhà cung cấp, 42 chào bán) | PostgreSQL qua Spring Data JPA |
| Giỏ nhu cầu | `localStorage` trên trình duyệt (`cart.js`) | đồng bộ vào bảng `carts`/`cart_items` khi đã đăng nhập |
| Đề xuất | lọc theo ngân sách + điểm gán sẵn trong `DemoCatalog` | gọi service đề xuất của DE |
| Ghi nhận hành vi | `tracking.js` ghi vào `localStorage`, không gửi mạng | gửi batch tới endpoint ingest, đẩy vào lakehouse |
| Trợ lý | `chatbot.js` trả lời theo kịch bản cố định | nối mô hình hội thoại |
| Xác thực | chưa có; `/login`, `/register`, `/profile`, `/admin` là giao diện xem trước | Spring Security + BCrypt, chặn `/admin` |

## Luồng hiện tại

```text
Trình duyệt ──GET──> StorefrontController ──> DemoCatalog (in-memory)
     │                      │
     │                      └──> Thymeleaf templates ──> HTML hoàn chỉnh
     └── localStorage: giỏ nhu cầu (cart.js), hành vi (tracking.js)
```

Không có lời gọi mạng nào ngoài việc tải chính trang web và tài nguyên tĩnh của nó.

## Luồng dự kiến

```text
Nhà cung cấp ──> Ingest ──> Lakehouse (DE) ──> Recommendation service
                                                     │
Trình duyệt <──HTML/JSON── Spring Boot ──────────────┘
                 │              │
                 │              └──> PostgreSQL (catalog, offers, users, carts)
                 └──event batch──> Ingest endpoint ──> Lakehouse
```

## Phân lớp trong `src/main/java/vn/nhom05/smartstore`

- `home/controller` — route và chuẩn bị model cho template. Toàn bộ 14 route hiện nằm ở `StorefrontController`; khi thêm nghiệp vụ, tách theo miền (`product`, `supplier`, `cart`, `recommendation`).
- `product/service/DemoCatalog` — **nguồn dữ liệu mẫu duy nhất**. Mọi trang đọc qua đây, nên khi có database chỉ cần thay lớp này bằng service thật mà không sửa template.
- `config` — `SecurityConfig` và `WebConfig` hiện còn rỗng (chưa có `spring-boot-starter-security` trong `pom.xml`).

## Quy ước giao diện

- Mỗi trang là một template hoàn chỉnh, dùng lại `fragments/head`, `fragments/header`, `fragments/footer`, `fragments/catalog` (`visual`, `categories`, `card`) và `fragments/chatbot-widget`.
- Widget trợ lý và vùng thông báo (`#toast`) nằm trong `fragments/footer`, nên có mặt trên mọi trang dùng footer; trang lỗi cố tình không có.
- JavaScript chia theo trách nhiệm, nạp `defer` trong `fragments/head`: `main.js` (menu, toast) → `tracking.js` (định nghĩa `window.storeTrack`) → `cart.js` → `chatbot.js` → `recommendation.js`. Các script sau gọi script trước qua `window.storeTrack?.()` / `window.storeToast?.()`, luôn dùng optional call để không phụ thuộc thứ tự nạp.
- Mọi script bọc `localStorage` trong `try/catch` và vẫn hoạt động khi trình duyệt chặn lưu trữ.

## Ranh giới với DE

Web **không** tính toán điểm đề xuất và **không** xử lý dữ liệu lớn. Web chịu trách nhiệm: render giao diện, thu thập hành vi, gửi hành vi đi, gọi API đề xuất và hiển thị kết quả. Hợp đồng dữ liệu hai chiều nằm ở [api-contracts.md](api-contracts.md) và [tracking-events.md](tracking-events.md).
