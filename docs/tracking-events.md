# Sự kiện hành vi

Danh sách sự kiện web ghi nhận và hình dạng dữ liệu gửi về hệ thống Data Engineering.

**Trạng thái hiện tại:** [`static/js/tracking.js`](../src/main/resources/static/js/tracking.js) đã ghi nhận đủ 6 loại sự kiện dưới đây, nhưng **chỉ lưu vào `localStorage` của trình duyệt, không gửi bất kỳ yêu cầu mạng nào**. Trang `/profile` đọc lại dữ liệu này để hiển thị lịch sử xem và số lượt hoạt động.

## Lưu trữ phía trình duyệt

| Khóa | Nội dung |
| --- | --- |
| `smart-store.events.v1` | mảng sự kiện, giữ tối đa **200** bản ghi mới nhất |
| `smart-store.tracking.optout` | `"true"` khi người dùng tạm dừng ghi nhận |
| `smart-store.cart.v1` | giỏ nhu cầu (của `cart.js`, không phải dữ liệu tracking) |

Mỗi bản ghi:

```json
{ "type": "product_view", "path": "/products/thinkpad-t14", "ts": 1774512000000, "meta": { "id": "thinkpad-t14" } }
```

`ts` là epoch millisecond. Bản ghi sai định dạng bị bỏ khi đọc; mọi truy cập `localStorage` bọc `try/catch` nên trình duyệt chặn lưu trữ thì trang vẫn chạy bình thường, chỉ không có lịch sử.

## Danh sách sự kiện

| `type` | Phát sinh khi | `meta` |
| --- | --- | --- |
| `page_view` | mọi trang, ngay khi `tracking.js` chạy | `{ title }` |
| `product_view` | mở trang chi tiết sản phẩm | `{ id, name, icon, price, url }` |
| `search` | URL có tham số `q` không rỗng | `{ query }` (cắt còn 100 ký tự) |
| `add_to_cart` | bấm nút `[data-add-cart]` chưa bị vô hiệu hóa | `{ offer }` — id chào bán |
| `recommendation_view` | xem kết quả đề xuất (`?submitted=true` hoặc `/recommendations/results`) | `{ category, budget }` |
| `chatbot_open` | mở widget trợ lý | `{}` |

`product_view` mang sẵn `name`/`icon`/`price` để trang `/profile` dựng lại danh sách "đã xem" mà không cần gọi server. Giá trị đọc từ `data-product-*` trên `<main>` của trang chi tiết — khi đổi template, giữ các thuộc tính này.

## Quy tắc ghi nhận

- **Không ghi dữ liệu định danh.** Không email, họ tên, số điện thoại. `search` chỉ giữ từ khóa người dùng tự nhập.
- **Tôn trọng lựa chọn tạm dừng.** Khi `smart-store.tracking.optout` bằng `"true"`, `window.storeTrack()` trả về ngay và không ghi gì. Công tắc nằm ở `/profile`.
- **Loại sự kiện là danh sách đóng.** `storeTrack()` bỏ qua `type` không nằm trong 6 loại trên, tránh rác dữ liệu khi thêm tính năng.
- **Script khác gọi qua `window.storeTrack?.(type, meta)`.** Luôn dùng optional call: nếu `tracking.js` chưa nạp hoặc bị chặn, tính năng gọi nó vẫn hoạt động.

## Khi nối với DE

1. Gửi theo batch tới `POST /api/v1/events` (xem [api-contracts.md](api-contracts.md)), tối đa 50 sự kiện mỗi lần, kèm `sessionKey`; dùng `navigator.sendBeacon` khi rời trang để không chặn điều hướng.
2. Chỉ xóa bản ghi khỏi `localStorage` sau khi nhận `202`, để mất mạng không mất dữ liệu.
3. Server gắn `received_at`, `user_id` (nếu đã đăng nhập) và ghi vào bảng `events` — cấu trúc ở [database.md](database.md) — trước khi đẩy sang lakehouse.
4. `ts` từ trình duyệt là giờ máy người dùng nên có thể lệch; khi phân tích, ưu tiên `received_at` và chỉ dùng `ts` để xếp thứ tự trong cùng một phiên.
5. Trước khi bật gửi dữ liệu, bổ sung thông báo cho người dùng và bảng chính sách; hiện `/profile` đã ghi rõ dữ liệu không rời khỏi trình duyệt, câu này phải cập nhật cùng lúc.
