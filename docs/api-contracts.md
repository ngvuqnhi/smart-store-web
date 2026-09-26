# Hợp đồng API

Trạng thái: **thiết kế dự kiến**. Bản hiện tại chỉ có route trả HTML (`StorefrontController`), chưa có endpoint JSON nào. Tài liệu này chốt hình dạng dữ liệu để FE và BE làm song song.

Quy ước chung:

- Base path `/api/v1`, `Content-Type: application/json; charset=utf-8`.
- Tiền là số nguyên **VND** (`25490000`), không phần thập phân, không chuỗi có dấu phân cách. Việc định dạng `25.490.000 ₫` là việc của FE.
- Thời gian theo ISO-8601 có múi giờ (`2026-09-26T17:30:00+07:00`).
- Phân trang: `?page=0&size=20`, phản hồi bọc trong `{ "items": [...], "page": 0, "size": 20, "total": 137 }`.
- Lỗi dùng một dạng duy nhất:

```json
{ "error": "NOT_FOUND", "message": "Không tìm thấy sản phẩm", "path": "/api/v1/products/abc" }
```

Mã lỗi: `BAD_REQUEST`, `UNAUTHORIZED`, `FORBIDDEN`, `NOT_FOUND`, `CONFLICT`, `UPSTREAM_UNAVAILABLE` (khi service đề xuất của DE không phản hồi).

## Danh mục và nhà cung cấp

`GET /api/v1/categories` → `[{ "id": "laptop", "name": "Laptop", "description": "...", "icon": "laptop" }]`

`GET /api/v1/suppliers` → `[{ "id": "tech", "name": "Supplier Tech", "description": "...", "location": "TP. Hồ Chí Minh", "rating": 4.8 }]`

## Sản phẩm

`GET /api/v1/products?q=&category=&sort=featured|price-asc|price-desc|rating&inStock=false`

Tìm kiếm phải **bỏ dấu** và khớp mọi từ bất kể thứ tự, giống `DemoCatalog.search` hiện tại (`"laptop dell"` và `"dell laptop"` cho cùng kết quả).

```json
{
  "items": [{
    "id": "dell-latitude-7420",
    "name": "Dell Latitude 7420 i7 16GB",
    "brand": "Dell",
    "categoryId": "laptop",
    "categoryName": "Laptop",
    "icon": "laptop",
    "rating": 4.7,
    "bestOffer": { "id": "dell-latitude-7420-tech", "supplierId": "tech", "supplierName": "Supplier Tech", "price": 25490000, "stock": 24, "score": 83 }
  }],
  "page": 0, "size": 20, "total": 14
}
```

`bestOffer` là **chào bán rẻ nhất còn hàng**; nếu mọi chào bán đều hết hàng thì trả chào bán đầu tiên kèm `stock: 0`. FE dựa vào quy tắc này để khóa nút thêm vào giỏ.

`GET /api/v1/products/{id}` → như trên, thêm `description`, `specs: ["Intel Core i7-1185G7", ...]` và `offers` đầy đủ (mỗi nhà cung cấp một phần tử, kể cả `stock: 0`).

## Giỏ nhu cầu

Giỏ định danh theo **chào bán** (`offerId`), không theo sản phẩm: cùng một sản phẩm từ hai nhà cung cấp là hai dòng. `quantity` trong khoảng 1–99 và không vượt `stock`.

- `GET /api/v1/cart` — giỏ của người đang đăng nhập, hoặc theo header `X-Anon-Key` với khách.
- `PUT /api/v1/cart/items/{offerId}` — body `{ "quantity": 2 }`; trả `409 CONFLICT` kèm `stock` hiện có nếu vượt tồn kho.
- `DELETE /api/v1/cart/items/{offerId}`
- `POST /api/v1/cart/merge` — body `{ "items": [{ "offerId": "...", "quantity": 2 }] }`, dùng khi khách đăng nhập để nhập giỏ `localStorage` vào giỏ tài khoản; xung đột lấy số lượng lớn hơn.

## Đề xuất

`POST /api/v1/recommendations` — body `{ "categoryId": "laptop", "maxBudget": 20000000, "sessionKey": "..." }`

```json
{
  "requestId": 4821,
  "modelVersion": "demo-0",
  "items": [{ "offerId": "swift-go-14-tech", "productId": "swift-go-14", "score": 94, "reason": "Còn hàng, trong ngân sách" }]
}
```

Chỉ trả chào bán còn hàng, `price <= maxBudget`, sắp giảm dần theo `score`. Khi service DE không phản hồi, BE trả `503 UPSTREAM_UNAVAILABLE`; FE khi đó hiển thị kết quả lọc theo giá và ghi rõ chưa có điểm AI.

## Ghi nhận hành vi

`POST /api/v1/events` — gửi theo batch, tối đa 50 sự kiện một lần, phản hồi `202 Accepted` với thân rỗng. Cấu trúc từng sự kiện và quy tắc chọn không ghi nhận ở [tracking-events.md](tracking-events.md).

## Nhận dữ liệu từ nhà cung cấp

`POST /api/v1/suppliers/{supplierId}/offers` (yêu cầu API key riêng của nhà cung cấp) — body là danh sách `{ "productId": "...", "price": 25490000, "stock": 24 }`. Đây là đường dữ liệu vào, phải xác thực và giới hạn tần suất trước khi mở.

## Xác thực

- `POST /api/v1/auth/register` — `{ "email": "...", "fullName": "...", "password": "..." }`, mật khẩu tối thiểu 8 ký tự, lưu bằng BCrypt.
- `POST /api/v1/auth/login` → phiên đăng nhập; `/admin` yêu cầu `role: ADMIN`.

Chưa triển khai: `SecurityConfig` còn rỗng và `/admin` đang công khai với dữ liệu mẫu. Phải bật xác thực **trước** khi nối dữ liệu thật.
