# Kiến trúc

Java 21, Spring Boot 3.5 (Spring MVC, Thymeleaf, Spring Security), JDBC, Flyway, PostgreSQL 14+. Môi trường chung dùng database `web_app` trên Neon: catalog trong schema `public` do pipeline ghi, dữ liệu của web trong schema `app`. Dev và test dùng PostgreSQL trên máy với bản sao cùng cấu trúc catalog.

```text
Trình duyệt ──HTML / JSON + session + CSRF──> Spring Boot
                                               │
                         ┌─────────────────────┼──────────────────────┐
                         ↓                     ↓                      ↓
              public.* (pipeline)            app.*           Provider đề xuất/chat
                catalog chỉ đọc        dữ liệu của web          bộ lọc / kịch bản
```

## Cấu trúc mã nguồn

Backend theo MVC, chia theo chức năng; mỗi chức năng có cùng các lớp:

```text
vn.nhom05.smartstore.<chức năng>
├── controller/   nhận request, lấy tài khoản từ phiên, gọi service (không SQL, không nghiệp vụ)
├── service/      nghiệp vụ: kiểm tra dữ liệu, quyền sở hữu, transaction, gọi provider
├── repository/   SQL duy nhất ở đây (JdbcTemplate, tham số hóa)
├── dto/          record request/response
└── provider/     điểm thay nguồn bên ngoài (AI, gửi email/SMS)
```

| Chức năng | Trách nhiệm |
| --- | --- |
| `home` | Render các trang storefront (danh sách, chi tiết, so sánh, nhà cung cấp, giỏ, tài khoản) |
| `product` | Đọc catalog `public`: chỉ mục tìm kiếm trong bộ nhớ (`CatalogIndex`), chi tiết sản phẩm, chào bán, lịch sử giá, chuyển trang nhà bán; nhóm thông số (`specSections`), bảo hành theo nhà bán (`warranties`), so sánh tối đa 3 sản phẩm (`compare`). Không ghi catalog |
| `user`, `config` | Đăng ký, xác thực bằng mã (`VerificationService`, gửi qua `CodeSender`), đăng nhập bằng email hoặc số điện thoại, hồ sơ, đổi email/số điện thoại/mật khẩu; Spring Security, CSRF, BCrypt |
| `cart` | Giỏ theo tài khoản, số lượng nhu cầu; giữ món không khả dụng ở cuối giỏ |
| `favorite` | Sản phẩm yêu thích (tối đa 500); trang `/favorites` render phía máy chủ bằng thẻ sản phẩm dùng chung, sắp xếp ở service |
| `preference` | Hồ sơ sở thích (khảo sát 4 câu); kiểm tra mã danh mục và thương hiệu theo catalog; API nội bộ cho AI xác thực bằng token dịch vụ |
| `tracking` | Nhận batch sự kiện, gắn tài khoản từ phiên, chống trùng bằng UUID |
| `recommendation` | Lọc ứng viên trên chỉ mục, kiểm tra lại giá trên database; gọi provider ngoài transaction rồi lưu yêu cầu và kết quả |
| `chatbot` | Hội thoại theo tài khoản; lưu tin USER, gọi provider ngoài transaction, lưu trả lời và thẻ sản phẩm |
| `admin` | Thống kê, quản lý vai trò/trạng thái tài khoản, độ mới catalog theo nhà bán |
| `common` | Lỗi API, định dạng tiền và chuỗi tìm kiếm, tên hiển thị tiếng Việt cho danh mục và nhà bán |

`ArchitectureTest` kiểm tra quy ước mỗi lần `./mvnw verify`: chỉ repository dùng JdbcTemplate, controller không gọi repository, service không đọc HTTP request, các chức năng gọi service của nhau chứ không dùng repository của chức năng khác, không import `*`. Flyway là nguồn DDL duy nhất.

## Đọc catalog

- **Chỉ mục trong bộ nhớ (`CatalogIndex`).** Nạp khi khởi động và làm mới nền theo `app.catalog-refresh` (mặc định 10 phút); lỗi làm mới thì giữ bản cũ. Mỗi sản phẩm giữ vài trường: tên đã bỏ dấu, danh mục, giá, số nhà bán, tình trạng, cấu hình đã đọc. Tìm kiếm, lọc, sắp xếp, đếm và phân trang chạy trên chỉ mục.
- **Database chỉ cho phần hiển thị.** Trang danh sách một truy vấn lấy chào bán tốt nhất của đúng các sản phẩm trên trang; trang chi tiết vài truy vấn theo khóa (sản phẩm, chào bán, ảnh, thông số, bảo hành).
- **So sánh trực tiếp trên cột bigint** của pipeline để dùng index. Bảng `app` lưu mã dạng chữ nên khi ghép bảng thì đổi kiểu phía `app`.
- **Quy đổi dữ liệu pipeline** gom ở `CatalogRepository`: giá 0 là chưa có giá; `is_pre_order`, `stock_status`, `stock_quantity` quyết định tình trạng. `is_active`/`is_current` là cờ chất lượng của bản Gold, không phải trạng thái bán, nên web không lọc theo hai cờ này; chỉ ẩn chào bán khi nhà bán bị tắt (`retailers.is_active`).
- **Cấu hình (`ProductConfig`).** RAM và ổ cứng đọc từ thông số (tên tiếng Việt hoặc mã của CellphoneS), thiếu thì đọc từ tên theo vị trí trong dãy cấu hình; CPU (kể cả `Ultra 5-225H`, `Core 7-240H`), kích thước màn hình (`27 inch`, `23.8Inch`, `65"`, `15.6″`) và kết nối (Wi-Fi, 4G/LTE, 5G, Cellular) đọc từ tên; dãy cấu hình viết gọn `16GD5/ 512G` cũng đọc được. Giá trị không chắc chắn để trống. Hai nhà bán ghi cùng một màn hình khi số tròn và số lẻ lệch dưới 0.6 inch (24 và 23.8) hoặc hai số lẻ lệch 0.1 inch (21.45 và 21.5).
- **Gom model.** Sản phẩm cùng `product_group_key` là một model, nhưng chỉ so giá các tin cùng cấu hình; nhóm có nhiều tin ở một nhà bán hoặc ghi khác kích thước màn hình, kết nối chỉ giữ các tin trùng mã máy trong tên (`ModelCodes`). Tin trùng tên tuyệt đối của cùng nhà bán (máy trưng bày) được coi là một sản phẩm. Danh sách hiện mỗi model cùng cấu hình một thẻ.
- **Phiên bản cùng dòng máy (`ProductFamilies`).** Các tin cùng hãng, cùng danh mục có tên giống nhau ngoài dung lượng, kích thước màn hình hoặc kết nối là các phiên bản của một dòng máy: RAM/ổ cứng của laptop, PC; bộ nhớ của điện thoại, ổ lưu trữ; kích thước của tivi, màn hình, màn hình tương tác, túi laptop; Wi-Fi/5G của máy tính bảng. Số inch nằm trong mã máy (Dell P2422H/P2722H, Samsung LS24…/LS27…, LG 43QNED80/55QNED80) cũng được nhận ra; CPU không phải phiên bản (i5-12400 và 12400F là hai CPU). Laptop, PC không ghi dung lượng trong tên được gom theo mã máy: cùng mã gốc, chỉ khác đuôi SKU (`S503MER-514400060W`/`-514400061W`, `X1504MA-BQ…`, `PHN16S-I51-…`); mỗi SKU là một nút dẫn tới đúng thẻ so giá của nó, cấu hình gộp từ mọi tin trong thẻ, CPU/GPU lấy thêm từ thông số `cpu`, `vga` khi tên không ghi. Cùng mã SKU mà khác RAM (bản nâng "– 32GB") là hai phiên bản. Nhãn chỉ ghi chiều khác nhau giữa các phiên bản, ví dụ `65 inch`, `11 inch · 5G · Lưu trữ 256 GB`, `Core i5-14400 · RAM 16 GB · Lưu trữ 512 GB`; SKU trùng cấu hình (khác màu, hệ điều hành) ghi thêm mã SKU. Phiên bản không phá nhóm so giá giữa các nhà bán: một tin chỉ bị tách khỏi nhóm của pipeline khi trong nhóm có tin không ghi rõ cùng dung lượng, CPU, GPU hoặc ghi khác kích thước màn hình, kết nối.
- **Bộ lọc và độ mới.** Bộ lọc hãng, RAM, bộ nhớ, CPU, GPU, nhà bán, khoảng giá chạy trên chỉ mục; CPU/GPU đọc từ tên, bỏ phụ kiện nhắc tên máy và số nhân GPU. Giá ghi nhận từ 3 ngày trở lên được gắn nhãn "Dữ liệu cũ" (`DataFreshness`).
- **Nội dung (`ProductContent`, `SpecLabels`).** Thông số dạng mã được dịch theo danh sách cho phép; sản phẩm thiếu thông số mượn của tin cùng model (ghi rõ nguồn). Mô tả HTML đi qua danh sách thẻ an toàn và bỏ từng câu quảng cáo. Ảnh dùng chung cho nhiều sản phẩm khác tên (logo, banner) bị bỏ.
- **Danh mục.** Hai bộ danh mục của pipeline được gộp theo tên tiếng Việt; lọc theo mục gộp gồm mọi danh mục cùng tên và toàn bộ danh mục hậu duệ, có kiểm tra đã thăm để không lặp vô hạn nếu dữ liệu có chu trình. Không viết cứng khóa vì pipeline cấp lại khóa khi nạp lại.
- **Dev/test cùng cấu trúc production.** `db/dev/V5__public_catalog_mirror.sql` dựng các bảng `public` từ dữ liệu mẫu, gồm cả các trường hợp khó của dữ liệu thật, để test chạy đúng câu SQL của production.

## Trang chi tiết sản phẩm

Thanh thông tin nhanh dưới tên sản phẩm gồm năm mục:

| Mục | Hành vi |
| --- | --- |
| Mô tả | Cuộn tới mục "Mô tả sản phẩm" (chỉ hiện khi có mô tả) |
| Thông số | Mở hộp thoại thông số đầy đủ, chia nhóm theo cùng bộ từ khóa với trang so sánh |
| So sánh | Thêm sản phẩm vào thanh so sánh |
| Bảo hành | Mở hộp thoại bảo hành theo từng nhà bán của cùng model, đọc từ `product_specifications` (`warranty_information`, `Bảo hành`, `Bảo hành chi tiết`, `Thời gian bảo hành`); nhà bán đang xem đứng đầu, kèm link tới trang nhà bán |
| Yêu thích | Lưu hoặc bỏ sản phẩm yêu thích |

Hộp thoại dùng phần tử `<dialog>` gốc của trình duyệt (`main.js`): đóng bằng nút ✕, phím Esc hoặc bấm ra ngoài; trên điện thoại hiển thị dạng bảng trượt từ dưới lên.

## Phiên, quyền và điều hướng

- Session JSESSIONID trong bộ nhớ ứng dụng, hết hạn sau 30 phút; cookie HttpOnly, SameSite=Lax, Secure ở `prod`. Mọi thao tác ghi, kể cả đăng nhập và đăng ký, cần CSRF. Form tài khoản khai báo `method="post"` để mật khẩu, mã và email không bao giờ nằm trên URL.
- Vai trò và trạng thái tài khoản được đọc lại mỗi request (trừ tài nguyên tĩnh) để khóa hoặc hạ quyền có hiệu lực ngay. Mã tài khoản lấy từ phiên, không nhận từ body.
- Tài khoản chưa xác thực email lẫn số điện thoại không đăng nhập được: kiểm tra chạy sau khi mật khẩu đúng, nên mật khẩu sai vẫn chỉ trả 401.
- Trang công khai theo GET, trừ `/cart`, `/favorites`, `/profile/**`, `/onboarding`, `/admin`. Trang riêng tư khi chưa đăng nhập chuyển tới `/login?next=<trang đang mở>`; API trả 401.
- **Sau khi đăng nhập hoặc đăng ký**, giao diện quay lại trang trong tham số `next`; tham số được giữ qua các bước xác thực, khảo sát sở thích và quên mật khẩu. Chỉ chấp nhận đường dẫn nội bộ (bắt đầu bằng `/`, không phải `//`), bỏ qua các trang đăng nhập/đăng ký. Không có `next` thì khách hàng về trang chủ, admin vào `/admin`; admin không được đưa tới trang chỉ dành cho khách hàng.
- Khách hàng chưa làm khảo sát sở thích được đưa tới `/onboarding?next=<trang đang mở>` từ mọi trang.

## Trình duyệt

| Script | Vai trò |
| --- | --- |
| `api.js` | CSRF, tài khoản hiện tại, gọi API, định dạng tiền (BigInt cho phần nguyên), xác định trang quay lại sau đăng nhập, gắn `next` vào các link Đăng nhập/Đăng ký |
| `main.js` | Menu, thông báo, ảnh sản phẩm, hộp thoại `<dialog>` |
| `account.js` | Đăng nhập, đăng ký, xác thực, quên mật khẩu, trang cá nhân; đổi nút tài khoản trên header và ẩn link chỉ dành cho khách khi đã đăng nhập |
| `cart.js`, `favorites.js`, `compare.js` | Giỏ, trái tim yêu thích và trang Yêu thích, thanh so sánh (trạng thái tạm trong `localStorage`, ẩn ở trang tài khoản, khảo sát và trang lỗi) |
| `preferences.js` | Khảo sát sở thích dạng chọn thẻ |
| `recommendation.js`, `chatbot.js` | Đề xuất, trợ lý chat |
| `tracking.js` | Hàng đợi sự kiện trong `sessionStorage`, UUID cố định khi gửi lại; xem [tracking-events.md](tracking-events.md) |
| `admin.js` | Trang quản trị |

## Giới hạn hiện tại

- Ảnh sản phẩm lấy thẳng từ CDN của nhà bán; ảnh lỗi thì hiện icon danh mục.
- Trang danh sách chưa có bộ lọc cấu hình/ngân sách riêng (thuộc chức năng đề xuất).
- Trang cá nhân hiện 50 sự kiện, 100 yêu cầu đề xuất và 100 hội thoại gần nhất; chưa phân trang.
- Provider đề xuất trả `FALLBACK`, không có điểm hay cá nhân hóa; provider chat trả lời theo kịch bản. Thay provider khi hợp đồng AI được chốt.
- `app.events` chưa có worker gửi cho nhóm dữ liệu; `synced_at` chỉ cập nhật sau khi có xác nhận tiếp nhận.
- Quy tắc pipeline ghi `public`, web chỉ đọc được thực hiện trong code; chưa tách credential riêng cho migration, pipeline và web.
