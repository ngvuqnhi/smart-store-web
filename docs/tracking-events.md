# Sự kiện hành vi

Trình duyệt gửi sự kiện tới backend (`tracking`: `EventController`, `EventService`; phía trình duyệt: `tracking.js`), backend lưu bền vững trong `app.events`. Lịch sử của tài khoản đọc từ database; `sessionStorage` chỉ là hàng đợi tạm để gửi lại. Chưa có worker gửi sự kiện cho nhóm dữ liệu.

## Hợp đồng ingest

`POST /api/v1/events`, JSON, CSRF bắt buộc. Tối đa 50 sự kiện mỗi batch:

```json
{
  "events": [{
    "id": "a8b7e61a-a3d0-4a27-9bbf-f17dcc3d9071",
    "type": "product_view",
    "occurredAt": "2026-11-04T04:30:00Z",
    "path": "/products/40371",
    "productId": "40371",
    "payload": {}
  }]
}
```

Server gắn `user_id` từ phiên, `session_key` từ khóa ngẫu nhiên của phiên server và `received_at` theo giờ server. Không nhận userId/sessionKey do client khai. timestamp phát sinh không được quá 5 phút trong tương lai; client có thể gửi lại bản cũ. Sự kiện không phải bằng chứng giao dịch.

| type | Thời điểm | Tham chiếu / payload |
| --- | --- | --- |
| page_view | Mở trang | payload.title tối đa 200 ký tự do browser tạo |
| product_view | Mở chi tiết | productId bắt buộc |
| search | Có q | payload.query được browser cắt 100 ký tự |
| add_to_cart | Sau khi bấm "Thêm vào giỏ" và API lưu thành công | offerId bắt buộc; sửa số lượng hoặc xóa trong trang giỏ không phát sự kiện này |
| recommendation_view | Hiển thị kết quả gợi ý | payload rỗng |
| chatbot_open | Mở widget khi đăng nhập | payload rỗng |
| outbound_click | Bấm link sang nhà cung cấp | offerId bắt buộc |

API giới hạn payload 10 khóa/4000 ký tự JSON; không cho event_type ngoài danh sách, path có thể NULL/bỏ trường; khi có phải bắt đầu `/` và tối đa 500 ký tự. `id`, `type`, `occurredAt`, `payload` bắt buộc; `payload` phải là object, có thể `{}`. `productId`/`offerId` là mã dạng chuỗi chữ số lấy từ API catalog (ví dụ `"40371"`), tối đa 120 ký tự và phải tồn tại nếu được lưu; phần tử `null` trong `events` bị từ chối (400). Payload là dữ liệu không tin cậy; frontend không gửi email/họ tên/mật khẩu. Từ khóa tìm kiếm có thể chứa thông tin cá nhân nên cần thống nhất cách lọc và thời hạn lưu trước khi gửi cho nhóm dữ liệu. Nếu có offerId, backend suy ra productId và từ chối productId mâu thuẫn.

## Chống trùng và lưu trữ

UUID được tạo một lần bằng crypto.randomUUID và giữ nguyên qua retry. PK events.id + INSERT ON CONFLICT DO NOTHING chống ghi trùng. Cùng một ID gửi lại không sửa payload/user của bản đã lưu. Batch ghi trong transaction. Phản hồi 200 với acceptedIds để client xóa đúng bản đã xác nhận (bao gồm ID đã tồn tại và ID bị bỏ qua do opt-out, không phải số dòng mới ghi); lỗi mạng không được coi là đã nhận.

Hàng đợi `smart-store.pending-events.v2` ở sessionStorage tối đa 200 bản. Gửi ngay, định kỳ 10 giây và khi trang chuyển hidden với fetch keepalive. Bản chờ được gắn chủ thể tài khoản/guest, không gửi lại dưới tài khoản khác. Đây là buffer hữu hạn, không bảo đảm giao nhận khi người dùng đóng tab trước khi gửi xong hoặc vượt giới hạn. Không lưu giỏ/hồ sơ trong buffer này.

Tài khoản ADMIN được xử lý như đã opt-out: hành vi xem để kiểm tra không phải hành vi mua sắm nên không lưu. Nếu tài khoản bật trackingOptOut, server vẫn kiểm tra payload/loại/thời gian/tham chiếu offer trước khi bỏ ghi và trả ignored=true; batch không hợp lệ vẫn có thể lỗi. Browser dừng tạo/gửi sự kiện khi biết tài khoản opt-out. Khi tải trang ở trạng thái opt-out, buffer được xóa; nếu vừa bật opt-out trên profile thì buffer hiện có bị tạm ngừng gửi, chưa được xóa ngay. Tắt opt-out trong cùng trang có thể gửi lại buffer đó. Thao tác giỏ/chat/request vẫn lưu dữ liệu phục vụ chức năng, không bị coi là tracking tùy chọn. Dữ liệu lịch sử cũ không tự xóa. Khách dùng session tạm, không có lịch sử xuyên thiết bị. Nhãn owner phía browser chỉ là user ID hoặc `guest`, không phải session ID; kiểm soát này không bảo đảm gắn lại đúng phiên guest sau khi phiên server hết hạn. Backend gắn user/session tại lúc nhận batch, không xác minh danh tính tại thời điểm phát sinh.

`GET /api/v1/me/events` đọc các loại sự kiện của tài khoản, chưa có tham số lọc riêng product_view. Profile hiện hiển thị 50 sự kiện gần nhất (loại và thời điểm), chưa có phân trang UI hoặc danh sách sản phẩm đã xem riêng. Request gọi thẳng API cart/redirect không tự tạo sự kiện: ghi nhận hiện do JavaScript trên web thực hiện.

`synced_at` giữ NULL cho tới khi có worker gửi và nhận được xác nhận; sau khi gửi vẫn giữ sự kiện để phục vụ lịch sử. Các điểm cần thống nhất với nhóm dữ liệu nằm ở [gold-data-requirements.md](gold-data-requirements.md#3-dữ-liệu-web-gửi-lại). Không có tín hiệu mua hàng hay doanh thu.
