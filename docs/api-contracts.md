# Hợp đồng API

Các route dưới đây là hợp đồng đang chạy. Base path `/api/v1`. JSON UTF-8; mọi cột tiền trả **chuỗi decimal luôn đúng 2 số lẻ**, ví dụ `"25990000.00"` (kể cả tổng giỏ rỗng `"0.00"`), ánh xạ `BigDecimal` ↔ `NUMERIC`. Serializer áp dụng cho mọi `BigDecimal` (kể cả score nếu sau này có giá trị), làm tròn về 2 số lẻ và không dùng dạng mũ dù nguồn ghi bao nhiêu số lẻ. Trình duyệt cũng nhận được giá nhiều số lẻ (`"1690000.0000"`). UUID là chuỗi. Không có stock số lượng, rating giả hoặc score trong catalog.

## Xác thực và lỗi

1. `GET /auth/csrf` → `{ "headerName": "X-CSRF-TOKEN", "token": "..." }`, giữ cookie JSESSIONID.
2. Mọi POST/PUT/PATCH/DELETE gửi token qua header đó, kể cả đăng ký/đăng nhập. Token cần lấy lại sau login/logout; giao diện tải lại trang.
3. `POST /auth/login` dùng **application/x-www-form-urlencoded**, trường `email` (nhận **email hoặc số điện thoại**) và `password`; thành công 200 `{ "authenticated": true, "role": "CUSTOMER", "explicitProfileCompleted": true }` (role là `ADMIN` hoặc `CUSTOMER`; giao diện điều hướng theo mục [Điều hướng sau đăng nhập](#điều-hướng-sau-đăng-nhập)). Sai thông tin hoặc tài khoản khóa: 401. Mật khẩu đúng nhưng tài khoản chưa xác thực: 403 `{ "message": "...", "verificationRequired": true }`, phiên được đánh dấu chờ xác thực và giao diện chuyển tới `/verify`. Không nhận JSON ở route này.
4. `POST /auth/logout` → 204, hủy phiên.

### Điều hướng sau đăng nhập

Trang đăng nhập, đăng ký, xác thực, quên mật khẩu và khảo sát sở thích nhận tham số `next` (trang người dùng đang xem trước đó). Giao diện gắn `next` vào mọi link Đăng nhập/Đăng ký và giữ nó qua các bước; trang riêng tư khi chưa đăng nhập chuyển tới `/login?next=<đường dẫn và query đã mã hóa>`. `next` chỉ được dùng khi là đường dẫn nội bộ (bắt đầu bằng `/`, không phải `//`, không chứa `\`) và không trỏ tới chính các trang đăng nhập/đăng ký.

| Kết quả | Trang đích |
| --- | --- |
| Khách hàng đã làm khảo sát | `next`, không có thì trang chủ `/` |
| Khách hàng chưa làm khảo sát | `/onboarding?next=…`; làm xong thì tới `next` hoặc `/` |
| Admin | `next`, trừ trang chỉ dành cho khách hàng (`/favorites`, `/cart`, `/profile/preferences`); không có thì `/admin` |
| Tài khoản chưa xác thực | `/verify?next=…` |

### Đăng ký và xác thực tài khoản

`POST /auth/register` nhận JSON `{ "email": "a@example.test", "phone": "0912345678", "password": "StrongPass123!", "fullName": "A" }` → 201 với Account, role mặc định CUSTOMER. Tài khoản **chưa được đăng nhập** cho tới khi xác thực **email hoặc số điện thoại** (người dùng chọn một trong hai); phiên được đánh dấu chờ xác thực. Email và số điện thoại đều bắt buộc, unique (email không phân biệt hoa thường): trùng thì 409. Số điện thoại là số di động Việt Nam, chấp nhận dấu cách/chấm/gạch và đầu `+84`/`84`, lưu dạng `0xxxxxxxxx` (10 chữ số, đầu 03/05/07/08/09); sai dạng: 400. Mật khẩu tối thiểu 8 ký tự, tối đa 72 byte UTF-8. Body có trường lạ như role/userId bị từ chối.

Các route sau dùng tài khoản đang chờ trong phiên (sau đăng ký, hoặc sau lần đăng nhập bị 403 `verificationRequired`); phiên không có tài khoản chờ: 401 "Phiên xác thực đã hết…".

- `GET /auth/verification` → `{ email, phone, emailVerified, phoneVerified, verified }`, email/số điện thoại đã che bớt (`cu***@example.test`, `091****678`).
- `POST /auth/verification/send` `{ "channel": "EMAIL" | "SMS" }` → CodeSent `{ channel, target, expiresInSeconds: 600, resendInSeconds: 60, revealedCode? }`. Chỉ gửi khi người dùng bấm chọn kênh (trang không tự gửi). Kênh đã xác thực: 409.
- `POST /auth/verification/confirm` `{ "channel": "EMAIL" | "SMS", "code": "123456" }` → `{ status, authenticated, role? }`. Đúng mã của **một** kênh là tài khoản đã xác thực; nếu ACTIVE, web **tự đăng nhập** (đổi mã phiên) và trả `authenticated: true` cùng role. Kênh còn lại xác thực sau ở trang cá nhân.

Quy tắc mã (dùng chung cho xác thực, quên mật khẩu, đổi email/số điện thoại): 6 chữ số, hết hạn sau 10 phút, nhập sai tối đa 5 lần (sau đó phải gửi mã mới). Gửi lại phải chờ 60 giây và mỗi mục đích tối đa 5 mã/giờ: vượt thì 429, riêng route yêu cầu đặt lại mật khẩu vẫn trả 200 chung để không phân biệt tài khoản. Mã gửi sau làm mã trước hết hiệu lực. Database chỉ lưu bản băm BCrypt (`app.verification_codes`). Mã sai: 400 "Mã không đúng. Còn N lần thử."; hết hạn hoặc chưa gửi: 400.

**Email và SMS chưa gửi thật.** `CodeSender` hiện chỉ ghi log (`SimulatedCodeSender`); khi có dịch vụ gửi thật thì thay bằng một bean khác, không đổi API. Khi `app.verification.reveal-code=true` (biến môi trường `VERIFICATION_REVEAL_CODE`; mặc định `true` ở dev/local/test, `false` ở prod), response gửi mã có thêm `revealedCode` để giao diện hiện mã cho người thử. Khi có dịch vụ gửi thật phải tắt.

### Quên mật khẩu

- `POST /auth/password-reset/request` `{ "identifier": "email hoặc số điện thoại" }` → 200 với cùng thông báo và `resendInSeconds: 60`, kể cả khi tài khoản không tồn tại hoặc đang bị giới hạn gửi mã. Chỉ gửi mã khi tài khoản ACTIVE, kênh tương ứng **đã xác thực** và còn trong giới hạn gửi. Khi bật chế độ thử `reveal-code`, lần gửi thành công có thêm `revealedCode`; chế độ này không bảo đảm che giấu sự tồn tại tài khoản. Production phải tắt chế độ thử. Phản hồi đồng nhất không bảo đảm thời gian xử lý giống nhau.
- `POST /auth/password-reset/confirm` `{ "identifier", "code", "newPassword", "confirmPassword" }` → 204. Mật khẩu mới 8–72 ký tự, nhập lại khớp; mã sai/hết hạn: 400. Sau đó đăng nhập bằng mật khẩu mới.

### Tài khoản đang đăng nhập

- `GET /me`: id, email, fullName, role, status, trackingOptOut, phone, emailVerified, phoneVerified; không có password_hash.
- Xác thực nốt kênh còn lại (email hiện tại, hoặc số điện thoại hiện tại): `POST /me/verification/send` `{ "channel": "EMAIL" | "SMS" }` → CodeSent; `POST /me/verification/confirm` `{ "channel", "code" }` → Account. Kênh đã xác thực: 409; tài khoản chưa có số điện thoại mà chọn SMS: 400. Cùng quy tắc mã như trên.
- `PATCH /me`: `{ "fullName": "A", "trackingOptOut": true }` → Account như GET. `trackingOptOut` bắt buộc; `fullName` tối đa 160 ký tự, bỏ hoặc NULL sẽ xóa tên hiện tại.
- `PUT /me/password`: `{ "currentPassword": "...", "newPassword": "...", "confirmPassword": "..." }` → 204. Mật khẩu hiện tại sai, mật khẩu mới dưới 8 ký tự hoặc quá 72 byte UTF-8, nhập lại không khớp, hoặc trùng mật khẩu cũ: 400. Phiên đang dùng vẫn giữ; lần đăng nhập sau dùng mật khẩu mới.
- Đổi email, hai bước: `PUT /me/email` `{ "email": "moi@example.test", "currentPassword": "..." }` → CodeSent (mã gửi tới **email mới**); `POST /me/email/confirm` `{ "code": "123456" }` → Account với email mới (chữ thường, đã xác thực). Email chỉ đổi khi nhập đúng mã. Mật khẩu sai hoặc email mới trùng email hiện tại: 400; email đã thuộc tài khoản khác: 409; hai tài khoản thử cố định (`admin@example.test`, `customer@example.test`) không đổi được email: 409. Phiên gắn với mã tài khoản nên vẫn giữ.
- Thêm/đổi số điện thoại, hai bước: `PUT /me/phone` `{ "phone": "0987654321", "currentPassword": "..." }` → CodeSent (SMS tới **số mới**); `POST /me/phone/confirm` `{ "code": "123456" }` → Account với số mới, đã xác thực. Số sai dạng, trùng số hiện tại hoặc mật khẩu sai: 400; số đã thuộc tài khoản khác: 409.
### Quyền và lỗi chung

- Chưa đăng nhập: 401 với API, chuyển tới `/login?next=…` với trang HTML riêng tư; thiếu quyền/CSRF: 403.
- Tài khoản ADMIN chỉ xem cửa hàng: giỏ (`/cart/**`), hội thoại (`/conversations/**`), lịch sử đề xuất (`GET /recommendations/**`) chỉ dành cho CUSTOMER; `POST /recommendations` từ ADMIN trả 403 `{ "message": "Tài khoản quản trị chỉ dùng để xem cửa hàng; ..." }`. Sự kiện của ADMIN được nhận nhưng không lưu (`ignored: true`).
- Validation: 400; không tồn tại hoặc không phải chủ sở hữu: 404; trùng email/số điện thoại hoặc vi phạm ràng buộc DB: 409; gửi mã quá nhanh hoặc quá nhiều: 429 (trừ route yêu cầu đặt lại mật khẩu); cập nhật giỏ với offer tồn tại nhưng không khả dụng: 409. Một ID FK không tồn tại khi ghi có thể trả 409, không phải mọi trường hợp đều 404.
- Lỗi controller trả `{ "status": 400, "message": "..." }`, có thể kèm path. Lỗi từ security filter có thể không có JSON; client không dựa vào body của 403.
- Session timeout 30 phút, lưu trong bộ nhớ ứng dụng. Sau restart cần đăng nhập lại.

## Catalog công khai

Catalog đọc từ schema `public` của pipeline. Mọi mã (sản phẩm, listing/chào bán, danh mục, nhà bán) là **chuỗi chữ số** lấy từ khóa bigint của pipeline, ví dụ `"25999"`; mã không phải số trả 404. Mỗi sản phẩm là một cấu hình cụ thể (pipeline tách cấu hình thành sản phẩm riêng); web không còn khái niệm biến thể.

| Method/path | Nội dung |
| --- | --- |
| GET `/categories` | Danh mục con đang có sản phẩm, nhiều sản phẩm trước: id, code (category_code), name (tiếng Việt), icon, parentId, productCount. Có thêm mục id `none` "Chưa phân loại" nếu có sản phẩm chưa gán danh mục. |
| GET `/suppliers` | Nhà bán đang hoạt động: id, code (retailer_name của pipeline), name (tên hiển thị), website (suy ra từ link sản phẩm), listingCount. |
| GET `/suppliers/{id}` | Một nhà bán. |
| GET `/products?q=&category=&sort=featured&inStock=false&page=0&size=20` | `{items,page,size,total}`; size 1–100, page 0–100.000, q tối đa 200 ký tự; sort featured/price-asc/price-desc. `category`: mã danh mục con, mã nhóm lớn (gồm cả danh mục con) hoặc `none`. Bộ lọc tùy chọn, áp dụng đồng thời: `brand` (mã thương hiệu), `ram`, `storage` (GB, 1 TB = 1024), `cpu`, `gpu` (mã lấy từ `/products/filters`), `supplier` (mã nhà bán; khi có, giá và tình trạng tính theo chào bán của nhà bán đó), `minPrice`, `maxPrice` (VND, số nguyên 0–1.000 tỷ). Bộ lọc riêng theo danh mục (mã lấy từ `/products/filters`): `type` (loại sản phẩm), `cpuLine`, `screen` (inch), `resolution`, `refresh` (Hz), `panel`, `network`, `connection`, `ramType`, `chipset`, `watt`, `cooler`, `formFactor`, `wifi`, `printTech`, `vram`, `watchSize`; giá trị chỉ gồm chữ, số, `.`, `+`, `-`, tối đa 40 ký tự, sai thì 400. Giá trị sai hoặc `minPrice > maxPrice` trả 400; sản phẩm chưa rõ cấu hình không khớp bộ lọc cấu hình. Item là thẻ sản phẩm: id, name, brand, categoryId, categoryName, icon, imageUrl, retailerCount, bestOffer, configuration (nhãn RAM/bộ nhớ web đọc được), variantCount (số phiên bản của cùng dòng máy); retailerCount và bestOffer tính trên cả model (các sản phẩm cùng `product_group_key`); mỗi model chỉ một item, `total` đếm theo model. featured: nhiều nhà bán trước, rồi còn hàng, có ảnh, mới cập nhật. |
| GET `/products/filters?q=&category=` (kèm các bộ lọc đang chọn) | Bộ lọc của danh mục đang xem: `{profile, facets:[{key,label,allLabel,options:[{value,label,count,selected}],active}], pricePresets:[{label,min,max}]}`. `profile` là tên nhóm bộ lọc (ví dụ "Màn hình": loại, hãng, kích thước, độ phân giải, tần số quét, tấm nền, nhà bán; "Điện thoại": hãng, RAM, bộ nhớ trong, 5G/4G, nhà bán; rỗng là bộ lọc chung). Không chọn danh mục thì lấy nhóm của loại sản phẩm, rồi của danh mục, chiếm từ 60% kết quả. `key` là tên tham số lọc của `/products`; `count` đếm theo model; bộ lọc chỉ có một giá trị mà mọi model đều có thì ẩn; danh sách trên 12 giá trị bỏ giá trị quá hiếm. Giá trị đọc từ tên và cấu hình sản phẩm (`ProductTraits`); CPU/GPU bỏ phụ kiện nhắc tên máy và số nhân GPU. |
| GET `/products/{id}` | Sản phẩm: id, name, brand, categoryId, categoryName, icon, descriptionHtml (HTML đã làm sạch, chỉ còn thẻ định dạng), images (URL http(s), đã tách ô nhiều URL, tối đa 8), specs (`[{name,value}]`, đã bỏ trường kỹ thuật của trang gốc), offers (chào bán đang hiển thị của chính sản phẩm và mọi sản phẩm cùng model theo `product_group_key` và cùng cấu hình RAM/ổ cứng/CPU; mỗi listing giữ nhà bán, URL và productId riêng; giá tăng dần, chưa có giá xếp cuối), bestOffer (tốt nhất của cả model), ownOffer (chào bán của chính sản phẩm/nhà bán đang xem; trang chi tiết hiện giá này ở khung đầu trang), variants (các phiên bản dung lượng, kích thước màn hình, kết nối của cùng dòng máy: productId, label như `27 inch`, `Wi-Fi · Lưu trữ 128 GB` hay `Core i5-14400 · RAM 8 GB · Lưu trữ 512 GB`, retailerCount, bestOffer, selected; giá và số nơi bán tính trên cả nhóm so giá của từng phiên bản). Mỗi offer có `freshness` (`recent`, `stale` khi ghi nhận từ 3 ngày trở lên, hoặc `unknown`) kèm nhãn hiển thị. Trang HTML `/products/{id}` còn có hộp thoại thông số chia nhóm và bảo hành theo từng nhà bán của cùng model (đọc từ `product_specifications`), render phía máy chủ, không có API riêng. |
| GET `/offers/{id}/history` | Mảng recordedAt, price, availability theo thời gian tăng dần (product_listing_snapshots); offer không tồn tại hoặc bị ẩn trả 404. |
| GET `/offers/{id}/redirect` | 302 tới product_url HTTPS đã lưu của listing đang hiển thị; không nhận URL từ client. Không tự ghi outbound_click. |

Offer (một dòng product_listings và lần ghi nhận dùng cho giá hiện tại: quan sát hiện hành `is_current` của bản Gold nếu có, không thì quan sát mới nhất) gồm id, productId, supplierId, supplierName, price, originalPrice, availability, sourceUrl, crawledAt (observed_at của lần ghi nhận đó, ISO-8601; NULL nếu chưa có), active (nhà bán đang bật, `retailers.is_active`; KHÔNG dựa vào `is_active` của products/listings vì đó là cờ chất lượng bản Gold), displayUnit (máy trưng bày: tên sản phẩm có chữ `Demo`/`trưng bày`, hoặc URL có `-demo-`/`-trung-bay-`). `availability`: IN_STOCK/LOW_STOCK/OUT_OF_STOCK/PRE_ORDER/UNKNOWN, lấy từ trường nghiệp vụ của snapshot (`is_pre_order`, `stock_status` + `stock_quantity`). bestOffer chọn chào bán có giá, còn hàng, rẻ nhất, và máy mới luôn đứng trước máy trưng bày dù máy trưng bày rẻ hơn (máy trưng bày chỉ được chọn khi không còn máy mới nào mua được). Trên trang chi tiết, máy mới và máy trưng bày của cùng nhà bán là hai dòng riêng, dòng trưng bày gắn nhãn và không được tô là giá tốt nhất. Giá của cả model (sắp xếp, lọc giá) cũng lấy theo máy mới. Đề xuất bỏ qua máy trưng bày; nếu không có thì giá biết được rẻ nhất để tham khảo (không cho thêm giỏ); không có chào bán thì id/price NULL, active=false.

Quy đổi dữ liệu pipeline (nằm ở `CatalogRepository.PRICE/AVAILABILITY`; các điểm cần xác nhận ở [gold-data-requirements.md](gold-data-requirements.md)): giá 0 hoặc `price_status=ZERO` là chưa có giá; `stock_status=REPORTED` với `stock_quantity > 0` là IN_STOCK, `= 0` là OUT_OF_STOCK; `IN_STOCK`/`LOW_STOCK`/`OUT_OF_STOCK` do pipeline ghi sẵn được giữ nguyên; `is_pre_order` là PRE_ORDER; `UNKNOWN`/thiếu là UNKNOWN. **Mua được** là IN_STOCK hoặc LOW_STOCK (sắp hết hàng vẫn là còn hàng) và có giá: cùng một quy tắc cho lọc "Chỉ còn hàng", chào bán tốt nhất, đề xuất và giỏ. Không mặc định UNKNOWN là còn hoặc hết hàng.

So sánh giá chỉ giữa các tin **cùng cấu hình**: tin cùng `product_group_key` nhưng khác RAM, ổ cứng hoặc CPU (đọc từ thông số, thiếu thì từ tên) được tách thành thẻ riêng; tin không rõ cấu hình trong nhóm có nhiều cấu hình được hiển thị riêng. Sắp xếp theo giá dùng đúng giá trên thẻ (chào bán mua được rẻ nhất, không có thì giá thấp nhất).

Tìm kiếm tương đối: không dấu, không phân biệt hoa thường, mỗi từ chỉ cần là một phần của chữ, không phụ thuộc thứ tự, xét tên, thương hiệu và tên danh mục. Số và đơn vị viết liền hay cách đều khớp ("16 GB" = "16gb", "144 Hz" = "144hz"). Từ từ 4 ký tự không có trong catalog được sửa lỗi gõ theo từ gần giống trong catalog (sai 1 chữ với từ 4–6 ký tự, 2 chữ với từ dài hơn; đổi chỗ hai chữ liền nhau tính 1), ví dụ "samsumg" → "samsung"; từ có chữ số không sửa. Khi có từ khóa và `sort=featured`, kết quả xếp theo độ khớp (trùng nguyên từ trong tên > đầu từ > một phần chữ > chỉ khớp hãng/danh mục; từ đã sửa lỗi gõ được nửa điểm), cùng điểm thì theo thứ tự nổi bật. Trang `/products` hiện dòng "đang hiện kết quả gần giống …" khi có từ bị sửa. Tìm, lọc, sắp xếp và đếm chạy trên chỉ mục catalog trong bộ nhớ của web (làm mới mỗi `app.catalog-refresh`, mặc định 10 phút); dữ liệu mới của pipeline hiện trên web chậm tối đa bằng khoảng này. `/products` chưa có bộ lọc RAM/ngân sách riêng; các bộ lọc này thuộc API đề xuất.

## Giỏ theo tài khoản

- `GET /cart` → `{ items, quantity, total, completeTotal, unavailableItems }`. Item: offerId, productId, productName, offer, quantity, subtotal, available. Các món mua được đứng trước, món **không khả dụng** (hết hàng, chưa có giá, nhà bán tạm ẩn, hoặc listing đã rời catalog sau lần nạp lại) xếp cuối với `available=false`, `subtotal=null`; listing đã rời catalog có `offer` và `productId` là null. Món không khả dụng **không bị xóa**: nhà bán có hàng lại hoặc listing xuất hiện lại thì tự mua được lại; khách tự xóa bằng DELETE. `unavailableItems` là số món không khả dụng.
- `PUT /cart/items/{offerId}` với `{ "quantity": 3 }` → giỏ sau cập nhật. 1–99; đây là nhu cầu, không giới hạn theo stock số lượng. Từ chối offer inactive, thiếu giá, hết hoặc chưa rõ hàng.
- `DELETE /cart/items/{offerId}` → giỏ sau xóa, idempotent.

GET không tạo giỏ; giỏ được tạo khi PUT đầu tiên thành công. PUT đặt số lượng tuyệt đối, không cộng dồn ở server. Giỏ thuộc user từ phiên; không nhận userId/anonKey. `quantity` cộng số lượng của mọi món; `total` chỉ cộng các món mua được; `completeTotal=false` khi có món không khả dụng chưa được tính để giao diện ghi chú. Không có merge giỏ khách, checkout hoặc giữ hàng.

## Đề xuất

`POST /recommendations` công khai, có CSRF:

```json
{"categoryId":"173","maxBudget":"30000000.00","needsText":"Học tập","preferences":{"brand":"Dell","ram":"16GB","storage":"512GB"}}
```

categoryId/maxBudget/needsText có thể bỏ; preferences mặc định `{}`, chỉ nhận brand/ram/storage. categoryId là mã danh mục dạng chuỗi chữ số lấy từ `GET /categories` (ví dụ `"173"`, không phải mã chữ như `"laptop"`), tối đa 40 ký tự, phải là mã danh mục tồn tại (danh mục con hoặc nhóm lớn; nhóm lớn gồm cả danh mục con), không thì 400; dùng NULL/bỏ trường để lấy mọi danh mục, không dùng chuỗi rỗng. needsText tối đa 2000 ký tự. Mỗi giá trị preferences là chuỗi không NULL, tối đa 120 ký tự; brand so theo mã thương hiệu như bộ lọc `/products` ("DELL", " Dell ", "dell" là một hãng; tên không còn chữ/số nào thì 400); ram/storage phải có dạng dung lượng như `16GB`, `1TB` (sai dạng thì 400) và khớp đúng cấu hình đã đọc của tin: ưu tiên thông số của pipeline ("Dung lượng RAM", "laptop_ram", "Ổ cứng", "o_cung_laptop", "hdd_sdd"..., cùng bảng tên với trang chi tiết), thiếu thì đọc tên theo vị trí: dãy cấu hình kiểu laptop "(i5/ 16GB/ 512GB SSD)" có mục đầu là RAM, mục sau hoặc dung lượng đi với SSD/HDD là ổ cứng; dung lượng cạnh chữ RAM/DDR là RAM. Vì vậy RAM 16GB không khớp bộ lọc ổ cứng 16GB, thẻ nhớ 32GB không bị coi là RAM 32GB, 1TB = 1024GB. Tin không rõ dung lượng thì không khớp. Ngân sách ≥ 0, tối đa 17 chữ số nguyên và 2 số lẻ. Phản hồi: requestId UUID, status, modelVersion, personalized, note, items (tối đa 10). Mỗi item: offerId, productId, productName, supplierId, supplierName, position, score NULL, reason, priceSnapshot. Mỗi sản phẩm tối đa một item (chào bán rẻ nhất trong ngân sách, hoặc đúng tin đăng AI nhắc tới); chỉ chào bán mua được (còn hàng hoặc sắp hết, có giá, không phải máy trưng bày) và trong ngân sách. `note` là một câu ngắn để hiện trên kết quả (có thể null), không lưu database.

**Hai nguồn đề xuất:**
- **Trợ lý AI** (`AiRecommendationProvider`, bật khi đặt `SHOPPING_AI_BASE_URL`, cùng AI với khung chat): web ghép danh mục, hãng, RAM, ổ cứng, ngân sách và nhu cầu thành một câu hỏi, mở một phiên AI riêng cho lần này (kèm `subject_id` khi đã đăng nhập để AI đọc hồ sơ sở thích), đổi sản phẩm AI chọn sang mã web qua `gold_key`, giữ thứ tự của AI. Phản hồi: status `SUCCESS`, modelVersion `shopping-advisor-api`, personalized true khi đã đăng nhập và làm khảo sát; reason là lý do AI đưa ra kèm "Lưu ý: ..." (giới hạn của sản phẩm); note là đoạn mở đầu câu trả lời của AI, kèm câu AI hỏi thêm nếu có. Bộ lọc vẫn chạy trước để kiểm tra đầu vào (sai thì 400, không tốn lượt AI); ngân sách 0 không gọi AI.
- **Bộ lọc** (`BudgetRecommendationProvider`, modelVersion `budget-filter-v2`, status `FALLBACK`, personalized false): dùng khi chưa đặt URL AI, hoặc AI lỗi/hết giờ chờ, hỏi lại, hay không có sản phẩm nào còn hàng trong ngân sách (khi đó note nói rõ lý do, ví dụ câu AI hỏi lại). Không chọn danh mục thì nhận danh mục từ needsText (tên danh mục hoặc cách gọi khác như "máy tính xách tay", "iphone"; tên dài khớp trước; bỏ tên dưới 4 ký tự như RAM, CPU), note ghi danh mục đã nhận. Mỗi model một kết quả. Có ngân sách: sản phẩm giá từ 60% ngân sách trở lên đứng trước, trong mỗi nhóm xếp theo nổi bật (nhiều nhà bán, còn hàng, có ảnh, mới cập nhật); không có ngân sách thì xếp theo nổi bật. reason giống nhau cho mọi item và nói rõ chưa dùng AI.

Yêu cầu/kết quả được lưu transaction; guest user_id NULL. `GET /recommendations?page=0&size=100` trả yêu cầu của tài khoản, mới nhất trước, size 1–100 (mặc định 100), page từ 0, sai thì 400; `GET /recommendations/{id}` trả `{request,items}` chỉ cho chủ sở hữu. Hai route lịch sử hiện trả tên cột snake_case (id, requested_at, max_budget, price_snapshot...); danh sách có thêm category_name, item_count, mỗi item chi tiết có thêm product_id, supplier_id, product_name, supplier_name (NULL nếu listing đã bị xóa). price_snapshot giữ nguyên khi catalog đổi giá; đây không phải snapshot đầy đủ catalog, tên trong lịch sử chi tiết được join từ listing hiện tại. Khách không truy cập lại request bằng ID đơn thuần. POST thành công trả 200, chưa có idempotency key: gửi lại tạo request mới. Cột status lưu `SUCCESS` (AI chọn) hoặc `FALLBACK` (ràng buộc V1 chỉ cho SUCCESS/FALLBACK/FAILED), model_version và personalized theo nguồn thật; trang cá nhân ghi "gợi ý của trợ lý AI" cho yêu cầu do AI chọn. Provider được gọi trước, ngoài transaction; provider lỗi thì không lưu gì, chưa lưu dòng FAILED.

Form hiện có danh mục, ngân sách (có lựa chọn "Không giới hạn", để trống là không giới hạn), RAM và nhu cầu tự nhập; API còn hỗ trợ brand/storage. Lịch sử trên profile chỉ tải 100 yêu cầu gần nhất và chưa có nút tải thêm.

## Hành vi

`POST /events` công khai, có CSRF. Body và retry xem [tracking-events.md](tracking-events.md). Phản hồi 200 `{acceptedIds:[UUID],ignored:false}`; `ignored: true` khi tài khoản tắt ghi nhận hoặc là ADMIN. Không còn hợp đồng 202 thân rỗng. `GET /me/events?page=0&size=50` chỉ tài khoản hiện tại, size 1–100, tối đa page 1.000.000; trả mảng id/type/productId/offerId/path/payload/occurredAt/productName/supplierName (tên có thể NULL).

## Hội thoại

Các route cần đăng nhập bằng tài khoản CUSTOMER và kiểm tra chủ sở hữu:

- `POST /conversations` với `{ "title": "Tìm laptop" }` → 200 `{id}`; title tùy chọn, tối đa 200 ký tự.
- `GET /conversations?page=0&size=100` → hội thoại mới cập nhật trước, size 1–100 (mặc định 100), page từ 0, sai thì 400; id/title/created_at/updated_at (snake_case).
- `GET /conversations/{id}/messages` → mảng id, sequenceNo, sender, content, modelVersion, createdAt, products (id/name), details. `details` chỉ có ở tin ASSISTANT do AI trả lời (lưu từ khi có V9), còn lại là null: `{status, steps:[nhãn bước], products:[{name, brand, price, availability, specs:[], reason, limitations:[], productId, offerId}]}`. `productId`/`offerId` là mã sản phẩm/tin đăng của web, tra từ `product_id`/`offer.listing_key` của AI qua cột `gold_key` của `public.products`/`public.product_listings`; không khớp thì null (giao diện tìm theo tên, không hiện nút Lưu/Thêm vào giỏ). Khoá Gold của AI không gửi xuống trình duyệt.
- `POST /conversations/{id}/messages` với `{ "content": "Laptop dưới 20 triệu" }` → toàn bộ tin nhắn sau thêm cặp USER/ASSISTANT. content không được chỉ có khoảng trắng, tối đa 2000 ký tự; widget hiện giới hạn 200 ký tự.

**Provider AI (`AdvisorChatProvider`)** bật khi đặt `SHOPPING_AI_BASE_URL` (ví dụ `https://it-seller-advisor.onrender.com`), chờ tối đa `SHOPPING_AI_TIMEOUT` (mặc định 90s). Java gọi Shopping Advisor API server-to-server; token phiên AI chỉ nằm trong RAM server, không xuống trình duyệt. Khi mở phiên, web gửi `POST /sessions` với body `{"subject_id":"<UUID tài khoản>"}` để AI tự đọc hồ sơ sở thích qua `GET /internal/subjects/{id}/explicit-profile`.
- Mỗi hội thoại web gắn một phiên AI (`POST /sessions` ở tin đầu). Mỗi lượt gửi `request_id` mới và `expected_version` là version nhận được lần trước; lỗi mạng, hết giờ hoặc 503 thì gửi lại một lần cùng `request_id`.
- 409: đọc lại phiên lấy version; phiên đang bận thì trả 409 "Trợ lý đang trả lời câu trước"; không bận thì gửi lại một lần. 401/404: mở phiên AI mới và gửi lại một lần (AI mất ngữ cảnh cũ). Lỗi khác, hoặc `status=source_unavailable`, hiện câu thông báo thân thiện, không đưa chi tiết lỗi của AI ra ngoài.
- Chỉ đọc answer, progress (nhãn), product_table (dự phòng product_cards), selected_products (reason, limitations); bỏ metadata, tool_trace và các trường debug.
- **Chưa gắn thẻ sản phẩm**: `product_id` của AI là khóa nội bộ phía AI, không khớp mã sản phẩm của web, nên `products` rỗng; widget dẫn "Tìm trên cửa hàng" sang `/products?q=<tên>`.
- **Lưu trữ**: `details` lưu trong cột `app.chat_messages.details` (V9), mở lại hội thoại cũ vẫn thấy các bước và bảng sản phẩm; khoá Gold của AI không lưu. Phiên AI (session id, token, version) vẫn chỉ giữ trong RAM (không dùng quá 6 giờ thì bỏ): khởi động lại server thì lượt mới mở phiên AI mới, AI không nhớ ngữ cảnh các lượt trước.

Khi không đặt URL, provider là kịch bản (`SampleChatProvider`): bỏ dấu câu hỏi, tìm tên danh mục (như "laptop", "điện thoại") xuất hiện trong câu, gắn tối đa 3 sản phẩm còn hàng rẻ nhất của danh mục đó; không diễn giải ngân sách trong câu chat. Mỗi lần gửi: lưu tin USER (khóa dòng conversation, cấp sequence_no tiếp theo), gọi provider ngoài transaction, rồi lưu tin ASSISTANT trong transaction thứ hai. Provider lỗi hoặc trả lời rỗng: 502, tin USER vẫn được lưu. productIds trùng hoặc không còn tồn tại trong catalog bị bỏ qua; việc kiểm tra mã này không xác nhận còn hàng. Chưa có idempotency key cho gửi tin nhắn: client không tự retry POST. Có thể thêm mới hội thoại qua API; widget mở hội thoại mới nhất và trang profile cho tiếp tục hội thoại cũ. Widget có nút "+ Mới" để bắt đầu hội thoại mới. GET messages trả toàn bộ tin nhắn, chưa phân trang.

## Sản phẩm yêu thích

Chỉ khách hàng (CUSTOMER), mã tài khoản lấy từ phiên. Lưu theo sản phẩm (mã thẻ sản phẩm), tối đa 500 mục; giá và tình trạng luôn lấy theo catalog hiện tại.

- `GET /favorites` → mảng `{productId, name, addedAt, product}` mới lưu trước; `product` là thẻ sản phẩm như trang danh sách (tên, hãng, danh mục, ảnh, số nơi bán, `bestOffer`), null khi sản phẩm đã rời catalog (mục vẫn giữ để khách tự bỏ).
- `GET /favorites/ids` → mảng mã sản phẩm, để tô trái tim trên các trang danh sách.
- `PUT /favorites/{productId}` (CSRF) → `{productId, favorite:true, count}`; chuẩn hóa mã số về dạng không có số 0 dư ở đầu; lưu lại sản phẩm đã có không tạo dòng mới; sản phẩm không có trong catalog 404; quá 500 mục 409. Kiểm tra giới hạn và thêm mục chạy trong một transaction có khóa tài khoản, kể cả khi gửi nhiều request đồng thời.
- `DELETE /favorites/{productId}` (CSRF) → `{productId, favorite:false, count}`; bỏ được cả mục đã rời catalog.
- Trang `/favorites?sort=recent|price-asc|price-desc|name` (chỉ khách hàng) render phía máy chủ bằng cùng thẻ sản phẩm với trang danh sách; sắp xếp ở máy chủ, mục đã rời catalog hiện dạng thẻ mờ. Bỏ thích trên trang thì thẻ biến mất ngay. Khách chưa đăng nhập bấm ♡ thì sang `/login?next=…`; admin không có nút ♡.

## So sánh sản phẩm

Trang `/compare?ids=1,2,3` công khai (khách chưa đăng nhập cũng xem được), render phía máy chủ từ `ProductComparison` (qua `CatalogService.compare`), tiêu đề trang dạng "So sánh A vs B". Tối đa 3 sản phẩm theo thứ tự chọn, bỏ mã trùng; mã không còn trong catalog bị bỏ và có ghi chú; quá 3 thì bỏ phần sau và có ghi chú; khác danh mục lớn (mở từ link cũ) thì cảnh báo.

- Dòng "Giá và nơi bán": giá tốt nhất (cột rẻ nhất được tô), tình trạng, số nơi bán.
- Dòng "Cấu hình chính": RAM và ổ cứng web đã đọc được (`ProductConfig`, cùng cách đọc với so giá cùng cấu hình), nên luôn so được kể cả khi nhà bán ghi thông số khác tên.
- Thông số nhà bán chia nhóm: Đồ họa (GPU), Bộ xử lý (CPU), RAM, Lưu trữ, Màn hình, Pin và sạc, Kết nối và cổng, Âm thanh và camera, Thiết kế và trọng lượng, Hệ điều hành, Thông tin khác (theo từ khóa trong tên thông số đã bỏ dấu). Tên thông số giống nhau được ghép một dòng; trong nhóm, thông số mọi sản phẩm cùng có xếp trước; ô thiếu hiện "—". Dòng có giá trị khác nhau (bỏ qua khoảng trắng, "16GB" = "16 GB") được tô nền; "Chỉ xem điểm khác biệt" ẩn dòng giống nhau và cả nhóm không có điểm khác.
- Hàng tên, giá của các sản phẩm luôn hiện khi cuộn bảng; còn chỗ thì có cột "+ Thêm sản phẩm" mở hộp tìm sản phẩm cùng danh mục.
- Chọn sản phẩm bằng ô "So sánh" trên thẻ sản phẩm, trang chi tiết, trang Yêu thích. **Chỉ so sánh sản phẩm cùng danh mục lớn, không bắt buộc cùng loại**: danh mục lớn là cấp cao nhất của cây danh mục (`CatalogIndex.Snapshot.topCategory`; thẻ và chi tiết sản phẩm có `topCategoryId`, `topCategoryName`). Laptop so được với máy tính để bàn (cùng "Máy tính"), CPU với card đồ họa (cùng "Linh kiện máy tính"); đang so sánh máy tính mà chọn màn hình thì bị chặn và nhắc "Xóa hết" để chọn danh mục khác. Thanh so sánh cuối màn hình có tiêu đề ("So sánh máy tính (2)"), các ô sản phẩm, ô "+ Thêm sản phẩm" (mở hộp tìm `GET /api/v1/products?q=&category=<danh mục lớn>`, gồm cả danh mục con), nút thu gọn, "So sánh ngay" (cần ít nhất 2) và "Xóa hết". Danh sách đang chọn là trạng thái tạm của trình duyệt (`localStorage`, khóa `smart-store.compare.v1`); thanh không hiện ở trang đăng nhập, đăng ký, xác thực, khảo sát sở thích và trang lỗi. Không có API hay bảng database riêng.

## Hồ sơ sở thích (khảo sát 4 câu)

Explicit Profile v1 theo đặc tả của nhóm AI. Khách hàng **bắt buộc làm một lần** sau khi tạo tài khoản và sửa lại ở trang cá nhân; admin không có hồ sơ. AI chỉ dùng hồ sơ làm ngữ cảnh mềm (cách hỏi, tiêu chí so sánh, ưu tiên nhẹ), không biến thành bộ lọc, và yêu cầu trong lượt chat luôn thắng hồ sơ. Khóa JSON của mục này là snake_case như đặc tả.

| Route | Ai gọi | Kết quả |
| --- | --- | --- |
| `GET /me/explicit-profile/options` | CUSTOMER | `domains` (11 mã cố định, kèm `label`, `description`), `categories` (16 danh mục nhiều sản phẩm nhất của catalog: `code`, `label`, `product_count`, `icon`), `brands` (24 thương hiệu nhiều sản phẩm nhất của catalog, cuối danh sách là `other`), `budget_bands` (7 khoảng: `code`, `label`, `min_vnd`, `max_vnd`), `limits` (`min_domains` 1, `max_domains` 2, `max_brands` 3, `max_categories` 4) |
| `GET /me/explicit-profile` | CUSTOMER | `{profile_version, completed, domains:[{code,label,priority}], preferred_brands:[{code,label}], preferred_categories:[{code,label}], budget_band:{code,label,min_vnd,max_vnd}, updated_at}`. Chưa làm khảo sát: `completed:false`, `profile_version` 0, mảng rỗng, `budget_band` null |
| `PUT /me/explicit-profile` | CUSTOMER, có CSRF | Body `{domains, preferred_brands, preferred_categories, budget_band}` thay toàn bộ hồ sơ, `profile_version` tăng 1; trả như GET |
| `GET /internal/subjects/{id}/explicit-profile` | Máy chủ AI, header `Authorization: Bearer <EXPLICIT_PROFILE_SERVICE_TOKEN>` | `{profileVersion, generatedAt, explicitProfile:{domains, preferredBrands, preferredCategories, budgetBand:{code,minVnd,maxVnd}}}` (camelCase theo hợp đồng với nhóm AI): chỉ mã, không nhãn, không dữ liệu tài khoản. `generatedAt` ISO-8601 UTC (`Z`), đến mili giây. Lọc lại trước khi trả: ≤ 2 lĩnh vực trong 11 mã, ≤ 3 hãng viết thường (bỏ `other`), ≤ 4 danh mục còn trong catalog; `flexible` gửi `budgetBand: null`. Chưa có hồ sơ: 200 với `profileVersion` 0, mảng rỗng, `budgetBand: null` |

- **Kiểm tra khi lưu** (sai trả 400, không lưu gì): `domains` 1–2 mã trong 11 mã, mã đầu là chính; `preferred_brands` 0–3 mã có trong catalog hoặc `other`; `preferred_categories` 0–4 mã danh mục có trong catalog (mã của mục đã gộp được đổi về mã đại diện, chọn hai mã cùng một mục là trùng); `budget_band` null hoặc một trong `under_10m`, `10m_15m`, `15m_20m`, `20m_30m`, `30m_50m`, `over_50m`, `flexible`; không chọn trùng, không có trường lạ như `user_id`. Giao diện còn bắt chọn một khoảng ngân sách (có `flexible` cho người chưa chắc).
- **Mã danh mục và thương hiệu** lấy từ catalog lúc lưu. Danh mục dùng mã của pipeline (ví dụ `laptop`), không dùng khóa vì khóa đổi sau mỗi lần nạp lại. Thương hiệu dùng tên bỏ dấu, chữ thường, nối bằng gạch ngang (`Lenovo` → `lenovo`, `Cooler Master` → `cooler-master`). Mã đã lưu mà không còn trong catalog vẫn được trả lại để người dùng tự bỏ chọn.
- **Bắt buộc một lần**: `GET /me` và phản hồi đăng nhập, xác thực có thêm `explicitProfileCompleted`. Khách hàng có giá trị `false` được giao diện đưa tới `/onboarding` từ bất kỳ trang nào. Tài khoản có từ trước cũng làm khảo sát một lần ở lần đăng nhập sau.
- **API nội bộ cho AI**: `id` là mã tài khoản (UUID) do web gửi kèm khi gọi AI. Token là chuỗi ngẫu nhiên ít nhất 32 ký tự đặt trong biến môi trường `EXPLICIT_PROFILE_SERVICE_TOKEN`; để trống thì route trả 404, sai token trả 401, phiên đăng nhập của khách không thay được token. AI đọc một lần ở đầu mỗi lượt chat, giữ `profile_version` cho cả lượt; lỗi hoặc hết giờ thì chạy như chưa cá nhân hóa.

## Quản trị

- `GET /admin/dashboard`: users/events/requests/products/pendingEvents; users/events/requests đếm tất cả dòng, products đếm mọi sản phẩm trong catalog, pendingEvents đếm `synced_at IS NULL`. Không suy ra doanh thu từ click.
- `GET /admin/users`: tối đa 200 tài khoản, không có hash mật khẩu; tên cột snake_case.
- `PATCH /admin/users/{id}`: `{ "role": "CUSTOMER", "status": "LOCKED" }`. Không tự khóa/hạ quyền Admin đang thao tác; phải còn ít nhất một Admin hoạt động.
- `GET /admin/catalog-status`: id/name/offers/last_crawled_at/last_updated_at (snake_case); đếm mọi listing của mỗi nguồn (khớp trang nhà bán); last_crawled_at là observed_at mới nhất của mọi snapshot, hai timestamp là MAX của nguồn, không bảo đảm mọi offer đều mới. UI hiện chỉ hiện thời điểm crawl, API có cả thời điểm cập nhật.

Không có endpoint cho nhà bán ghi giá: catalog do pipeline ghi vào database, web không nhận dữ liệu tự khai là nhà cung cấp.
