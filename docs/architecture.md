# Kiến trúc

Java 21, Spring Boot 3.5 (Spring MVC, Thymeleaf, Spring Security), JDBC, Flyway, PostgreSQL 14+. Môi trường chung dùng database `web_app` trên Neon: catalog trong schema `public` do pipeline ghi, dữ liệu của web trong schema `app`. Dev và test dùng PostgreSQL trên máy với bản sao cùng cấu trúc catalog.

```text
Trình duyệt ──HTML / JSON + session + CSRF──> Spring Boot
                                               │
                         ┌─────────────────────┼──────────────────────┐
                         ↓                     ↓                      ↓
              public.* (pipeline)            app.*            Provider chat
                catalog chỉ đọc        dữ liệu của web       trợ lý AI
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
| `home` | Render các trang storefront (danh sách, chi tiết, so sánh, nhà cung cấp, giỏ, tài khoản, Trợ lý AI) |
| `product` | Đọc catalog `public`, không ghi. `CatalogService` là cửa vào duy nhất cho controller và chức năng khác (danh sách, danh mục, hãng, nhà bán, thẻ sản phẩm), giao việc cho: `CatalogIndex` (chỉ mục trong bộ nhớ, nạp lại định kỳ) + `ModelGrouping` (gom tin nhiều nhà bán thành model) + `CategoryTree` (gộp danh mục cùng tên, danh mục con), `CatalogSearch` + `SearchMatcher` (tìm kiếm), `CatalogFiltering` + `FilterProfiles` + `ProductTraits` (bộ lọc theo danh mục), `CatalogOrder` (sắp xếp), `ProductDetails` (chi tiết, bảo hành), `ProductVariants` (phiên bản cùng dòng), `ProductComparison` + `SpecGroups` (so sánh tối đa 3 sản phẩm, nhóm thông số). Đọc tên/thông số: `ProductConfig`, `ProductFamilies`, `ModelCodes`, `SpecMatch`, `ProductContent` |
| `user`, `config` | Đăng ký, xác thực bằng mã (`VerificationService`, gửi qua `CodeSender`), đăng nhập bằng email hoặc số điện thoại, hồ sơ, đổi email/số điện thoại/mật khẩu; Spring Security, CSRF, BCrypt (`SecurityConfig`: quyền theo đường dẫn, đăng nhập JSON, lỗi 401/403; `AccountRefreshFilter`: đọc lại vai trò, trạng thái mỗi request) |
| `cart` | Giỏ theo tài khoản, số lượng nhu cầu; giữ món không khả dụng ở cuối giỏ |
| `favorite` | Sản phẩm yêu thích (tối đa 500); trang `/favorites` render phía máy chủ bằng thẻ sản phẩm dùng chung, sắp xếp ở service |
| `preference` | Hồ sơ sở thích (khảo sát 4 câu); kiểm tra mã danh mục và thương hiệu theo catalog; hồ sơ chỉ lưu ở web, chưa gửi cho AI |
| `tracking` | Nhận batch sự kiện, gắn tài khoản từ phiên, chống trùng bằng UUID |
| `chatbot` | Hội thoại theo tài khoản; lưu tin USER, gọi provider ngoài transaction (`AdvisorChatProvider` gọi AI server-to-server; chưa cấu hình AI thì `NoAiChatProvider` chỉ báo chưa kết nối), lưu trả lời kèm các bước và sản phẩm gợi ý (`details`) |
| `admin` | Thống kê, quản lý vai trò/trạng thái tài khoản, độ mới catalog theo nhà bán |
| `common` | Lỗi API, định dạng tiền và chuỗi tìm kiếm, tên hiển thị tiếng Việt cho danh mục và nhà bán |

`ArchitectureTest` kiểm tra quy ước mỗi lần `./mvnw verify`: chỉ repository dùng JdbcTemplate, controller không gọi repository, service không đọc HTTP request, các chức năng gọi service của nhau chứ không dùng repository của chức năng khác, không import `*`. Flyway là nguồn DDL duy nhất.

## Đọc catalog

- **Chỉ mục trong bộ nhớ (`CatalogIndex`).** Nạp khi khởi động và làm mới nền theo `app.catalog-refresh` (mặc định 10 phút); lỗi làm mới thì giữ bản cũ. Mỗi sản phẩm giữ vài trường: tên đã bỏ dấu, danh mục, giá, số nhà bán, tình trạng, cấu hình đã đọc. Tìm kiếm, lọc, sắp xếp, đếm và phân trang chạy trên chỉ mục. Tìm kiếm (`SearchMatcher`): mỗi từ phải có trong tên, hãng hoặc danh mục; đơn vị viết liền ("16 GB" → "16gb"); từ không có trong từ điển của catalog được sửa theo từ gần giống (khoảng cách sửa chữ 1–2); có từ khóa thì xếp theo độ khớp trước. Từ điển dựng lại mỗi khi chỉ mục được nạp lại.
- **Database chỉ cho phần hiển thị.** Trang danh sách một truy vấn lấy chào bán tốt nhất của đúng các sản phẩm trên trang; trang chi tiết vài truy vấn theo khóa (sản phẩm, chào bán, ảnh, thông số, bảo hành).
- **So sánh trực tiếp trên cột bigint** của pipeline để dùng index. Bảng `app` lưu mã dạng chữ nên khi ghép bảng thì đổi kiểu phía `app`.
- **Quy đổi dữ liệu pipeline** gom ở `CatalogRepository`: giá 0 là chưa có giá (hiện "Liên hệ nhà bán"); tồn kho (`is_pre_order`, `stock_status`, `stock_quantity`) chỉ trả trong API, web không hiện và không dùng vì dữ liệu các nhà bán không đồng đều. `is_active`/`is_current` là cờ chất lượng của bản Gold, không phải trạng thái bán, nên web không lọc theo hai cờ này; chỉ ẩn chào bán khi nhà bán bị tắt (`retailers.is_active`).
- **Cấu hình (`ProductConfig`).** RAM và ổ cứng đọc từ thông số (tên tiếng Việt hoặc mã của CellphoneS), thiếu thì đọc từ tên theo vị trí trong dãy cấu hình; CPU (kể cả `Ultra 5-225H`, `Core 7-240H`), kích thước màn hình (`27 inch`, `23.8Inch`, `65"`, `15.6″`) và kết nối (Wi-Fi, 4G/LTE, 5G, Cellular) đọc từ tên; dãy cấu hình viết gọn `16GD5/ 512G` cũng đọc được, kể cả khi hai đầu dãy dính chữ (`Galaxy A07 4GB/128GB`, `/ 16GB / 256GB Chính hãng`); một dung lượng lẻ từ 64 GB trong dãy (`DTXS/128GB`) là bộ nhớ lưu trữ, không phải RAM; tên chỉ có hai dung lượng mà một cái đi với SSD/HDD ("16GB 512GB SSD") thì cái còn lại là RAM; "6Gb/s", "80Gbps" là tốc độ truyền, không phải dung lượng. Cỡ mặt đồng hồ (`46mm`, chỉ khi tên có "watch"/"đồng hồ", 38–52 mm; "44/45/46/49mm" của dây đeo là nhiều cỡ nên bỏ qua) và màu đọc từ tên. Màu chỉ đọc ở chỗ nhà bán hay ghi màu: trong ngoặc, sau " - ", sau "/", sau chữ "màu"; mọi từ của cụm phải là từ chỉ màu, từ đầu là màu gốc (đen, trắng, xanh, black, silver...), nên "Red switch", "WD Purple", "kèm adapter" không bị coi là màu; tên ghi hai màu khác nhau thì bỏ trống. Giá trị không chắc chắn để trống. Hai nhà bán ghi cùng một màn hình khi số tròn và số lẻ lệch dưới 0.6 inch (24 và 23.8) hoặc hai số lẻ lệch 0.1 inch (21.45 và 21.5).
- **Gom model.** Sản phẩm cùng `product_group_key` là một model, nhưng chỉ so giá các tin cùng cấu hình; nhóm có nhiều tin ở một nhà bán hoặc ghi khác kích thước màn hình, kết nối chỉ giữ các tin trùng mã máy trong tên (`ModelCodes`). Tin trùng tên tuyệt đối của cùng nhà bán được coi là một sản phẩm. Danh sách hiện mỗi model cùng cấu hình một thẻ. Pipeline chưa gom được phần lớn tin (thiếu hãng, mã máy, hoặc mỗi nhà bán một danh mục) nên `ModelGrouping` gom thêm theo `NameMatching` (từ 19/12/2026, tạm thời cho tới khi pipeline sửa): cùng tên dòng máy sau khi bỏ chữ loại hàng đầu tên ("Điện thoại", "Laptop"…), hãng, đuôi "Chính hãng…", phần trong ngoặc, màu, chữ "Demo" (giữ dung lượng, "cũ"/"đã sử dụng", "nhập khẩu", "combo"), hoặc chung một mã máy SKU (chữ số xen kẽ, từ 6 ký tự; đoạn đầu ngắn như `15-`, `GA6H-`, `GV-` được bỏ). Chỉ gom khi có từ hai nhà bán, cùng hãng (hãng trống thì đọc từ tên theo danh sách hãng của catalog), không khác mã máy (mỗi bên có một mã bên kia không có là hai máy, kể cả mã có cỡ đứng đầu chỉ một chữ cái như tivi TCL `75C655`/`75C69B`; SKU Samsung `SM-A276BZBDXXV` chỉ so phần mã máy `SM-A276B` vì phần sau là màu, vùng bán; một bên có thêm SKU thì mã chung phải từ 8 ký tự vì mã ngắn như `15IPH11`, `DC14255` là cả một đời máy), không lệch cấu hình, màn hình, kết nối; bỏ qua mã sau "dùng cho", "tương thích". Các màu của cùng nhà bán vào chung model để so giá với nhà bán không ghi màu; trang chi tiết hiện mỗi nhà bán một dòng và vẫn có nút chọn màu dẫn về đúng màu (tin không ghi màu thì không đánh dấu màu nào).
- **Giá trên thẻ bằng giá ở trang chi tiết.** Trang chi tiết hiện mỗi nhà bán một dòng: tin có giá trước tin chưa có giá, rồi đúng sản phẩm đang xem, rồi rẻ nhất (`Offer.onePerRetailer`). Thẻ trong danh sách, tìm kiếm, trang chủ giữ sản phẩm của thẻ nếu trang của nó đã hiện đúng giá tốt nhất của model; không thì mở sản phẩm khác cùng model có trang hiện giá đó (như màu rẻ nhất), ưu tiên sản phẩm cùng danh mục vì các nhà bán xếp cùng sản phẩm vào danh mục khác nhau (Phúc Anh xếp tivi vào "Cameras"). Nhờ vậy giá trên thẻ luôn là giá tốt nhất của trang mở ra và danh mục trên thẻ thường trùng trang chi tiết; hãng và danh mục của thẻ vẫn theo sản phẩm đã khớp bộ lọc. Thẻ yêu thích giữ đúng sản phẩm đã lưu và lấy giá theo trang của sản phẩm đó.
- **Trang nhà bán.** Giống danh sách lọc theo nhà bán đó: mỗi model một dòng, giá là chào bán tốt nhất của nhà bán trong model (có giá, máy mới trước tin chưa có giá và máy trưng bày); số sản phẩm của nhà bán ở danh sách nhà bán, trang nhà bán và bộ lọc nhà bán là một số, đếm theo model.
- **Máy trưng bày (QĐ2).** `Offer.isDisplayUnitName` nhận diện theo tên (`Demo`, `trưng bày`), SQL nhận diện theo URL (`CatalogRepository.DISPLAY_URL`: `-demo-`, `-trung-bay-`). Máy trưng bày vẫn hiện, có nhãn "Hàng trưng bày", nhưng không bao giờ thắng máy mới có giá khi chọn giá tốt nhất (`Offer.BEST`, giá model trong `CatalogIndex`). Bảng so giá giữa các nhà bán và trang nhà bán cũng gắn nhãn "Trưng bày" cho ô/dòng là máy trưng bày.
- **Phiên bản cùng dòng máy (`ProductFamilies`).** Các tin cùng hãng, cùng danh mục có tên giống nhau ngoài dung lượng, kích thước màn hình, kết nối, cỡ mặt đồng hồ hoặc màu là các phiên bản của một dòng máy: RAM/ổ cứng của laptop, PC; bộ nhớ của điện thoại, ổ lưu trữ; kích thước của tivi, màn hình, màn hình tương tác, túi laptop; Wi-Fi/5G của máy tính bảng; 42/46 mm của Apple Watch; màu của chuột, bàn phím, loa, điện thoại (nhãn màu giữ cách nhà bán viết, có dấu: `Tím Oải Hương`, `Xanh bạc hà`). Apple Watch "GPS" và "GPS 5G" vẫn là hai dòng riêng vì tên bản GPS không ghi kết nối. Số inch nằm trong mã máy (Dell P2422H/P2722H, Samsung LS24…/LS27…, LG 43QNED80/55QNED80) cũng được nhận ra; CPU không phải phiên bản (i5-12400 và 12400F là hai CPU). Laptop, PC không ghi dung lượng trong tên được gom theo mã máy: cùng mã gốc, chỉ khác đuôi SKU (`S503MER-514400060W`/`-514400061W`, `X1504MA-BQ…`, `PHN16S-I51-…`); mỗi SKU là một nút dẫn tới đúng thẻ so giá của nó, cấu hình gộp từ mọi tin trong thẻ, CPU/GPU lấy thêm từ thông số `cpu`, `vga` khi tên không ghi. Cùng mã SKU mà khác RAM (bản nâng "– 32GB") là hai phiên bản. Nhãn chỉ ghi chiều khác nhau giữa các phiên bản, ví dụ `65 inch`, `11 inch · 5G · Lưu trữ 256 GB`, `Core i5-14400 · RAM 16 GB · Lưu trữ 512 GB`, `46 mm`, `Lưu trữ 256 GB · Đen`; SKU trùng cấu hình (khác màu, hệ điều hành) ghi thêm mã SKU. Phiên bản không phá nhóm so giá giữa các nhà bán: một tin chỉ bị tách khỏi nhóm của pipeline khi trong nhóm có tin không ghi rõ cùng dung lượng, CPU, GPU, ghi màu khác (tin không ghi màu vẫn ở chung nhóm) hoặc ghi khác kích thước màn hình, kết nối, cỡ mặt đồng hồ.
- **Bộ lọc theo danh mục và độ mới.** Mỗi danh mục có bộ lọc riêng khai báo trong `FilterProfiles` (laptop: RAM, ổ cứng, dòng CPU, GPU, màn hình; màn hình: kích thước, độ phân giải, tần số quét, tấm nền; tivi: kích thước, độ phân giải, công nghệ; RAM: dung lượng, DDR; nguồn: công suất…) và khoảng giá chọn nhanh hợp với mức giá của danh mục. Thuộc tính đọc một lần khi dựng chỉ mục (`ProductTraits`: loại sản phẩm theo cụm từ đầu tên, độ phân giải, Hz, tấm nền, chipset, công suất…), lọc chạy trên chỉ mục. Danh mục của Gold lẫn lộn (Camera chứa tivi, Gia dụng chứa tủ lạnh) nên danh mục lớn có thêm bộ lọc "Loại sản phẩm". CPU/GPU đọc từ tên, bỏ phụ kiện nhắc tên máy và số nhân GPU. Giá ghi nhận từ 3 ngày trở lên được gắn nhãn "Dữ liệu cũ" (`DataFreshness`).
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

Script dùng ở mọi trang nằm trong `fragments/head.html`; script riêng của một trang được thêm ngay trước `</body>` của trang đó.

| Script | Vai trò |
| --- | --- |
| `api.js` | CSRF, tài khoản hiện tại, gọi API, định dạng tiền (BigInt cho phần nguyên), thời gian, icon, link sản phẩm, xác định trang quay lại sau đăng nhập, gắn `next` vào các link Đăng nhập/Đăng ký |
| `main.js` | Menu, thông báo, ảnh sản phẩm, hộp thoại `<dialog>`; đổi nút tài khoản trên header và ẩn link chỉ dành cho khách khi đã đăng nhập |
| `forms.js` | Dùng chung cho form tài khoản: kiểm tra email, số điện thoại, mã, mật khẩu; gửi form; gửi lại mã có đếm ngược; nút hiện mật khẩu |
| `auth.js` | Đăng nhập, đăng ký, xác thực sau đăng ký, quên mật khẩu |
| `profile.js`, `profile-history.js` | Trang cá nhân: thông tin tài khoản, hồ sơ, đăng xuất; lịch sử hoạt động, hội thoại (mở ở trang Trợ lý AI) |
| `account-edit.js` | Đổi email, số điện thoại, mật khẩu; xác thực nốt email hoặc số điện thoại |
| `cart.js`, `favorites.js`, `compare.js` | Giỏ, trái tim yêu thích và trang Yêu thích, thanh so sánh (trạng thái tạm trong `localStorage`, ẩn ở trang tài khoản, khảo sát và trang lỗi) |
| `preferences.js` | Khảo sát sở thích dạng chọn thẻ |
| `chat-view.js` | Dùng chung cho hai giao diện trợ lý: vẽ tin nhắn, các bước, thẻ sản phẩm AI gợi ý (dữ liệu hiển thị lấy từ catalog web); ghi nhớ câu hỏi đang chờ trong `sessionStorage` |
| `chatbot.js` | Khung chat ở góc màn hình (mọi trang trừ `/assistant`), nút mở toàn trang |
| `assistant.js` | Trang Trợ lý AI: cột lịch sử hội thoại, khung chat, hội thoại đang mở trên URL `?c=` |
| `price-history.js` | Biểu đồ và bảng lịch sử giá trên trang chi tiết |
| `tracking.js` | Hàng đợi sự kiện trong `sessionStorage`, UUID cố định khi gửi lại; xem [tracking-events.md](tracking-events.md) |
| `catalog-filters.js` | Thanh lọc trang sản phẩm: chip theo bộ lọc của danh mục, dính dưới header khi cuộn, mỗi chip mở một hộp chọn có số model (điện thoại: tấm trượt từ dưới; chip sát mép phải mở về bên trái), chọn là tự lọc lại, đổi danh mục thì bỏ lựa chọn của danh mục cũ; không có JS vẫn lọc được bằng nút Áp dụng |
| `admin.js` | Trang quản trị |

## Giới hạn hiện tại

- Ảnh sản phẩm lấy thẳng từ CDN của nhà bán; ảnh lỗi thì hiện icon danh mục.
- Trang cá nhân tải lịch sử theo trang (30 sự kiện, 10 hội thoại mỗi lần), nút "Xem thêm" nạp trang kế.
- Khi đặt `SHOPPING_AI_BASE_URL`, trợ lý (widget và trang `/assistant`) gọi Shopping Advisor API; không đặt thì chỉ báo chưa kết nối AI. Trang Đề xuất AI dạng form đã gỡ ngày 13/12/2026; `V10` xóa hai bảng `recommendation_*` cùng dữ liệu cũ. Phiên AI (mã, token, version) lưu cùng hội thoại từ V13; sản phẩm AI chọn được đổi sang mã web qua `gold_key`, chi tiết câu trả lời chat lưu từ V9. Xem [api-contracts.md](api-contracts.md#hội-thoại).
- `app.events` chưa có worker gửi cho nhóm dữ liệu; `synced_at` chỉ cập nhật sau khi có xác nhận tiếp nhận.
- Quy tắc pipeline ghi `public`, web chỉ đọc được thực hiện trong code; chưa tách credential riêng cho migration, pipeline và web.
