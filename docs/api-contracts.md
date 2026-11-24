# Hợp đồng API hiện hành

Đối chiếu controller, service, Spring Security và JavaScript ngày **05/11/2026**.

Backend đã triển khai với PostgreSQL và dữ liệu mẫu. Các route dưới đây là hợp đồng hiện chạy; phần tích hợp Gold/AI vẫn chờ. Base path `/api/v1`. JSON UTF-8; mọi cột tiền trả **chuỗi decimal**, ví dụ `"25990000.00"`, ánh xạ `BigDecimal` ↔ `NUMERIC(19,2)`. Serializer áp dụng cho mọi `BigDecimal`, kể cả score nếu sau này có giá trị; không bảo đảm luôn đủ hai số lẻ (tổng giỏ rỗng có thể là `"0"`). UUID là chuỗi. Không có stock số lượng, rating giả hoặc score trong catalog.

## Xác thực và lỗi

1. `GET /auth/csrf` → `{ "headerName": "X-CSRF-TOKEN", "token": "..." }`, giữ cookie JSESSIONID.
2. Mọi POST/PUT/PATCH/DELETE gửi token qua header đó, kể cả đăng ký/đăng nhập. Token cần lấy lại sau login/logout; giao diện tải lại trang.
3. `POST /auth/login` dùng **application/x-www-form-urlencoded**, trường `email`, `password`; thành công 200 `{ "authenticated": true, "role": "CUSTOMER" }` (role là `ADMIN` hoặc `CUSTOMER`; giao diện chuyển admin tới `/admin`, khách hàng tới `/profile`), sai/khóa 401. Không nhận JSON ở route này.
4. `POST /auth/logout` → 204, hủy phiên.

`POST /auth/register` nhận JSON `{ "email": "a@example.test", "password": "StrongPass123!", "fullName": "A" }` → 201 với Account (id/email/fullName/role/status/trackingOptOut), role mặc định CUSTOMER; không tự đăng nhập. Email unique không phân biệt hoa thường; password tối thiểu 8 ký tự, tối đa 72 byte UTF-8. Body có trường lạ như role/userId bị từ chối.

- `GET /me`: id, email, fullName, role, status, trackingOptOut; không có password_hash.
- `PATCH /me`: `{ "fullName": "A", "trackingOptOut": true }` → Account như GET. `trackingOptOut` bắt buộc; `fullName` tối đa 160 ký tự, bỏ hoặc NULL sẽ xóa tên hiện tại. Chưa có đổi email/mật khẩu.
- Chưa đăng nhập: 401 API, chuyển `/login` đối với HTML riêng tư; thiếu quyền/CSRF: 403.
- Tài khoản ADMIN chỉ xem cửa hàng: giỏ (`/cart/**`), hội thoại (`/conversations/**`), lịch sử đề xuất (`GET /recommendations/**`) chỉ dành cho CUSTOMER; `POST /recommendations` từ ADMIN trả 403 `{ "message": "Tài khoản quản trị chỉ dùng để xem cửa hàng; ..." }`. Sự kiện của ADMIN được nhận nhưng không lưu (`ignored: true`).
- Validation: 400; không tồn tại hoặc không phải chủ sở hữu: 404; trùng email hoặc vi phạm ràng buộc DB: 409; cập nhật giỏ với offer tồn tại nhưng không khả dụng: 409. Một ID FK không tồn tại khi ghi có thể trả 409, không phải mọi trường hợp đều 404.
- Lỗi controller trả `{ "status": 400, "message": "..." }`, có thể kèm path. Lỗi từ security filter có thể không có JSON; client không dựa vào body của 403.
- Session timeout 30 phút, lưu trong bộ nhớ ứng dụng. Sau restart cần đăng nhập lại.

## Catalog công khai

Catalog đọc từ schema `public` của pipeline (database dùng chung `web_app` trên Neon; trước 24/11 là Supabase). Mọi mã (sản phẩm, listing/chào bán, danh mục, nhà bán) là **chuỗi chữ số** lấy từ khóa bigint của pipeline, ví dụ `"25999"`; mã không phải số trả 404. Mỗi sản phẩm là một cấu hình cụ thể (pipeline tách cấu hình thành sản phẩm riêng); web không còn khái niệm biến thể.

| Method/path | Nội dung |
| --- | --- |
| GET `/categories` | Danh mục con đang có sản phẩm, nhiều sản phẩm trước: id, code (category_code), name (tiếng Việt), icon, parentId, productCount. Có thêm mục id `none` "Chưa phân loại" nếu có sản phẩm chưa gán danh mục. |
| GET `/suppliers` | Nhà bán đang hoạt động: id, code (retailer_name của pipeline), name (tên hiển thị), website (suy ra từ link sản phẩm), listingCount. |
| GET `/suppliers/{id}` | Một nhà bán. |
| GET `/products?q=&category=&sort=featured&inStock=false&page=0&size=20` | `{items,page,size,total}`; size 1–100, page 0–100.000, q tối đa 200 ký tự; sort featured/price-asc/price-desc. `category`: mã danh mục con, mã nhóm lớn (gồm cả danh mục con) hoặc `none`. Item là thẻ sản phẩm: id, name, brand, categoryId, categoryName, icon, imageUrl, retailerCount, bestOffer; retailerCount và bestOffer tính trên cả model (các sản phẩm cùng `product_group_key`); mỗi model chỉ một item, `total` đếm theo model. featured: nhiều nhà bán trước, rồi còn hàng, có ảnh, mới cập nhật. |
| GET `/products/{id}` | Sản phẩm: id, name, brand, categoryId, categoryName, icon, descriptionHtml (HTML đã làm sạch, chỉ còn thẻ định dạng), images (URL http(s), đã tách ô nhiều URL, tối đa 8), specs (`[{name,value}]`, đã bỏ trường kỹ thuật của trang gốc), offers (chào bán đang hiển thị của chính sản phẩm và mọi sản phẩm cùng model theo `product_group_key`; mỗi listing giữ nhà bán, URL và productId riêng; giá tăng dần, chưa có giá xếp cuối), bestOffer (tốt nhất của cả model), ownOffer (chào bán của chính sản phẩm/nhà bán đang xem; trang chi tiết hiện giá này ở khung đầu trang). |
| GET `/offers/{id}/history` | Mảng recordedAt, price, availability theo thời gian tăng dần (product_listing_snapshots); offer không tồn tại hoặc bị ẩn trả 404. |
| GET `/offers/{id}/redirect` | 302 tới product_url HTTPS đã lưu của listing đang hiển thị; không nhận URL từ client. Không tự ghi outbound_click. |

Offer (một dòng product_listings và lần ghi nhận dùng cho giá hiện tại: quan sát hiện hành `is_current` của bản Gold nếu có, không thì quan sát mới nhất) gồm id, productId, supplierId, supplierName, price, originalPrice, availability, sourceUrl, crawledAt (observed_at của lần ghi nhận đó, ISO-8601; NULL nếu chưa có), active (nhà bán đang bật, `retailers.is_active`; KHÔNG dựa vào `is_active` của products/listings vì đó là cờ chất lượng bản Gold). `availability`: IN_STOCK/LOW_STOCK/OUT_OF_STOCK/PRE_ORDER/UNKNOWN, lấy từ trường nghiệp vụ của snapshot (`is_pre_order`, `stock_status` + `stock_quantity`). bestOffer chọn chào bán có giá, còn hàng, rẻ nhất; nếu không có thì giá biết được rẻ nhất để tham khảo (không cho thêm giỏ); không có chào bán thì id/price NULL, active=false.

Quy đổi dữ liệu pipeline (giả định, chờ nhóm dữ liệu xác nhận; nằm ở `CatalogRepository.PRICE/AVAILABILITY`): giá 0 hoặc `price_status=ZERO` là chưa có giá; `stock_status=REPORTED` với `stock_quantity > 0` là IN_STOCK, `= 0` là OUT_OF_STOCK; `UNKNOWN`/thiếu là UNKNOWN. Không mặc định UNKNOWN là còn hoặc hết hàng.

Tìm kiếm không dấu, khớp mọi từ không phụ thuộc thứ tự, xét tên, thương hiệu và tên danh mục. Tìm, lọc, sắp xếp và đếm chạy trên chỉ mục catalog trong bộ nhớ của web (làm mới mỗi `app.catalog-refresh`, mặc định 10 phút); dữ liệu mới của pipeline hiện trên web chậm tối đa bằng khoảng này. `/products` chưa có bộ lọc RAM/ngân sách riêng; các bộ lọc này thuộc API đề xuất.

## Giỏ theo tài khoản

- `GET /cart` → `{ items, quantity, total, completeTotal, removedItems }`. Item: offerId, productId, productName, offer, quantity, subtotal. Listing đã bị pipeline xóa hẳn (nạp lại với mã mới) được bỏ khỏi giỏ ngay khi đọc; `removedItems` là số món vừa bỏ để giao diện báo cho khách (các lần đọc sau là 0).
- `PUT /cart/items/{offerId}` với `{ "quantity": 3 }` → giỏ sau cập nhật. 1–99; đây là nhu cầu, không giới hạn theo stock số lượng. Từ chối offer inactive, thiếu giá, hết hoặc chưa rõ hàng.
- `DELETE /cart/items/{offerId}` → giỏ sau xóa, idempotent.

GET không tạo giỏ; giỏ được tạo khi PUT đầu tiên thành công. PUT đặt số lượng tuyệt đối, không cộng dồn ở server. Giỏ thuộc user từ phiên; không nhận userId/anonKey. Chào bán bị ẩn vẫn nằm trong giỏ với active=false. subtotal NULL khi chưa có giá; total chỉ cộng giá biết được, completeTotal=false để giao diện thông báo. `completeTotal` chỉ phản ánh đủ giá, không bảo đảm mọi món còn hàng; tổng vẫn cộng món ngừng hiển thị nếu còn giá. Không có merge giỏ khách, checkout hoặc giữ hàng.

## Đề xuất

`POST /recommendations` công khai, có CSRF:

```json
{"categoryId":"laptop","maxBudget":"30000000.00","needsText":"Học tập","preferences":{"brand":"Dell","ram":"16GB","storage":"512GB"}}
```

categoryId/maxBudget/needsText có thể bỏ; preferences mặc định `{}`, chỉ nhận brand/ram/storage. categoryId tối đa 40 ký tự, phải là mã danh mục tồn tại (danh mục con hoặc nhóm lớn; nhóm lớn gồm cả danh mục con), không thì 400; dùng NULL/bỏ trường để lấy mọi danh mục, không dùng chuỗi rỗng. needsText tối đa 2000 ký tự. Mỗi giá trị preferences là chuỗi không NULL, tối đa 120 ký tự; brand so khớp đúng thương hiệu (không phân biệt hoa thường); ram/storage phải có dạng dung lượng như `16GB`, `1TB` (sai dạng thì 400) và khớp khi thông số tương ứng ("Dung lượng RAM", "laptop_ram", "Ổ cứng"...) chứa đúng dung lượng đó (16GB không khớp 116GB), hoặc tên sản phẩm chứa nó; với RAM, tên chỉ được tính khi dung lượng đứng cạnh chữ RAM/DDR hoặc nằm trong dãy cấu hình kiểu laptop "/ 16GB/", để thẻ nhớ 32GB không bị coi là RAM 32GB. Ngân sách ≥ 0, tối đa 17 chữ số nguyên và 2 số lẻ. Phản hồi: requestId UUID, status FALLBACK, modelVersion budget-filter-v1, personalized false, items (tối đa 10). Mỗi item: offerId, productId, productName, supplierId, supplierName, position, score NULL, reason, priceSnapshot. Sắp giá tăng dần rồi offerId, chỉ chào bán xác nhận còn hàng và trong ngân sách. Mỗi kết quả là một offer; cùng sản phẩm có thể xuất hiện nhiều lần từ các nhà cung cấp, không phải tối đa 10 sản phẩm khác nhau. Không khẳng định đã xử lý needsText hoặc cá nhân hóa.

Yêu cầu/kết quả được lưu transaction; guest user_id NULL. `GET /recommendations` trả tối đa 100 yêu cầu gần nhất của tài khoản; `GET /recommendations/{id}` trả `{request,items}` chỉ cho chủ sở hữu. Hai route lịch sử hiện trả tên cột snake_case (id, requested_at, max_budget, price_snapshot...); danh sách có thêm category_name, item_count, mỗi item chi tiết có thêm product_id, supplier_id, product_name, supplier_name (NULL nếu listing đã bị xóa). price_snapshot giữ nguyên khi catalog đổi giá; đây không phải snapshot đầy đủ catalog, tên trong lịch sử chi tiết được join từ listing hiện tại. Khách không truy cập lại request bằng ID đơn thuần. POST thành công trả 200, chưa có idempotency key: gửi lại tạo request mới. Hiện service chỉ lưu FALLBACK. Provider được gọi trước, ngoài transaction; provider lỗi thì không lưu gì, chưa lưu dòng FAILED.

Form hiện có danh mục, ngân sách (bắt buộc trên UI), RAM và nhu cầu tự nhập; API còn hỗ trợ brand/storage. Lịch sử trên profile chỉ tải 100 yêu cầu gần nhất và chưa có nút tải thêm.

## Hành vi

`POST /events` công khai, có CSRF. Body và retry xem [tracking-events.md](tracking-events.md). Phản hồi 200 `{acceptedIds:[UUID],ignored:false}`; `ignored: true` khi tài khoản tắt ghi nhận hoặc là ADMIN. Không còn hợp đồng 202 thân rỗng. `GET /me/events?page=0&size=50` chỉ tài khoản hiện tại, size 1–100, tối đa page 1.000.000; trả mảng id/type/productId/offerId/path/payload/occurredAt/productName/supplierName (tên có thể NULL).

## Hội thoại

Các route cần đăng nhập bằng tài khoản CUSTOMER và kiểm tra chủ sở hữu:

- `POST /conversations` với `{ "title": "Tìm laptop" }` → 200 `{id}`; title tùy chọn, tối đa 200 ký tự.
- `GET /conversations` → tối đa 100 hội thoại, id/title/created_at/updated_at (snake_case).
- `GET /conversations/{id}/messages` → mảng id, sequenceNo, sender, content, modelVersion, createdAt, products (id/name).
- `POST /conversations/{id}/messages` với `{ "content": "Laptop dưới 20 triệu" }` → toàn bộ tin nhắn sau thêm cặp USER/ASSISTANT. content không được chỉ có khoảng trắng, tối đa 2000 ký tự; widget hiện giới hạn 200 ký tự.

Provider hiện là kịch bản, tìm mã danh mục (như laptop) trong câu đã bỏ dấu để gắn tối đa 3 thẻ; không diễn giải ngân sách trong câu chat. Mỗi lần gửi: lưu tin USER (khóa dòng conversation, cấp sequence_no tiếp theo), gọi provider ngoài transaction, rồi lưu tin ASSISTANT trong transaction thứ hai. Provider lỗi hoặc trả lời rỗng: 502, tin USER vẫn được lưu. productIds trùng hoặc không có/đã ngừng bán trong catalog bị bỏ qua, không gây lỗi. Chưa có idempotency key cho gửi tin nhắn: client không tự retry POST. Có thể thêm mới hội thoại qua API; widget mở hội thoại mới nhất và trang profile cho tiếp tục hội thoại cũ. Widget có nút "+ Mới" để bắt đầu hội thoại mới. GET messages trả toàn bộ tin nhắn, chưa phân trang.

## Quản trị

- `GET /admin/dashboard`: users/events/requests/products/pendingEvents; users/events/requests đếm tất cả dòng, products đếm mọi sản phẩm trong catalog, pendingEvents đếm `synced_at IS NULL`. Không suy ra doanh thu từ click.
- `GET /admin/users`: tối đa 200 tài khoản, không có hash mật khẩu; tên cột snake_case.
- `PATCH /admin/users/{id}`: `{ "role": "CUSTOMER", "status": "LOCKED" }`. Không tự khóa/hạ quyền Admin đang thao tác; phải còn ít nhất một Admin hoạt động.
- `GET /admin/catalog-status`: id/name/offers/last_crawled_at/last_updated_at (snake_case); đếm mọi listing của mỗi nguồn (khớp trang nhà bán); last_crawled_at là observed_at mới nhất của mọi snapshot, hai timestamp là MAX của nguồn, không bảo đảm mọi offer đều mới. UI hiện chỉ hiện thời điểm crawl, API có cả thời điểm cập nhật.

Không có endpoint nhà bán ghi giá. Gold sẽ đồng bộ qua pipeline với quyền DB riêng khi chốt hợp đồng; web không nhận payload tự khai là nhà cung cấp.
