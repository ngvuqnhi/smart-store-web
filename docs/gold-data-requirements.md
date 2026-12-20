# Yêu cầu dữ liệu với nhóm dữ liệu

Tài liệu ghi lại cách web đang hiểu dữ liệu catalog do pipeline ghi vào các bảng `public` và các điểm cần nhóm dữ liệu xác nhận hoặc xử lý. Số liệu lấy từ bản catalog chép sang Neon ngày 24/11/2026 (26.299 sản phẩm, 6 nhà bán). Các quy đổi của web nằm tập trung ở `CatalogRepository`, `ProductConfig`, `ProductContent` để điều chỉnh nhanh khi có xác nhận.

## 1. Giả định web đang dùng

| Chủ đề | Cách web xử lý | Cần xác nhận |
| --- | --- | --- |
| Tình trạng hàng | `stock_status` chỉ có `REPORTED`/`UNKNOWN`. `REPORTED` + `stock_quantity > 0` là còn hàng, `= 0` là hết hàng, còn lại là chưa rõ; `is_pre_order` là đặt trước. Giá trị `IN_STOCK`/`LOW_STOCK`/`OUT_OF_STOCK` nếu pipeline ghi sẵn thì giữ nguyên | Phong Vũ báo số lượng 0 cho khoảng 9.500 tin đăng: 0 nghĩa là hết hàng hay không công bố số lượng. Từ 18/12/2026 web bỏ hẳn tồn kho vì không đồng đều giữa các nhà bán |
| Giá | `price = 0` hoặc `price_status = ZERO` (khoảng 4.400 tin) là chưa có giá. `product_catalog_current.min_price` tính cả giá 0 nên web tự tổng hợp từ bảng gốc | Quy ước giá 0 |
| Cờ `is_active`/`is_current` | Là cờ chất lượng của bản Gold (quan sát hợp lệ, đã xác minh, không xung đột, phân loại được), không phải trạng thái bán; web không lọc theo cờ này | Đã xác nhận |
| Danh mục | Hai bộ danh mục cùng tồn tại: cấu hình (`CONFIGURED_UNVERIFIED`) và gốc của nhà bán (`UNKNOWN`). Web gộp mục trùng tên tiếng Việt, chỉ bỏ danh mục ngừng dùng | Ánh xạ danh mục gốc sang danh mục cấu hình; có sản phẩm xếp nhầm danh mục |
| Thông số | Hầu hết dòng `product_specifications` là trường kỹ thuật của trang gốc (`url_path`, `meta_title`…). Web chỉ hiện dòng có `attribute_key` hoặc tên đọc được; dịch mã CellphoneS theo danh sách cho phép | Chuẩn hóa tên thuộc tính và đơn vị |
| Bảo hành | Đọc các thông số `warranty_information`, `Bảo hành`, `Bảo hành chi tiết`, `Thời gian bảo hành` của từng tin đăng (hơn 3.000 sản phẩm có dữ liệu) | Một trường bảo hành chuẩn cho mọi nguồn; một số tin FPT Shop lấy nhầm chân trang làm tên thông số |
| Cấu hình | RAM, ổ cứng đọc từ thông số (`Dung lượng RAM`, `laptop_ram`, `Ổ cứng`, `Bộ nhớ trong`…), thiếu thì từ tên; khoảng một nửa laptop có thông số RAM | Thông số cấu hình đầy đủ hơn |

## 2. Yêu cầu với pipeline

1. **Khóa ổn định giữa các lần nạp.** Lần nạp ngày 20/11 cấp lại toàn bộ khóa. Web lưu mã tin đăng, sản phẩm, danh mục trong giỏ, yêu thích, hội thoại và sự kiện. Đổi khóa có thể làm mất liên kết; tái sử dụng khóa còn có thể khiến dữ liệu cũ trỏ nhầm sang sản phẩm khác. Lưu mã dạng chữ và bỏ FK không giải quyết rủi ro này. Đề nghị upsert theo khóa tự nhiên (`gold_key`), không reset bộ đếm khóa (`RESTART IDENTITY`), có ánh xạ chuyển khóa khi bắt buộc thay đổi. Tin ngừng bán cần cờ vòng đời riêng đã thống nhất với web; `is_active` hiện là cờ chất lượng và web không dùng để ẩn tin.
2. **Gom model đúng.** Không gom hai cấu hình khác nhau vào một `product_group_key`; gom theo mã máy đầy đủ. Web hiện tự tách nhóm lẫn cấu hình (RAM/ổ cứng/CPU) và nhóm gom nhầm (một nhà bán xuất hiện hai lần trong nhóm). Phần lớn sản phẩm chưa tách được thương hiệu/mã máy nên chưa được gom; thương hiệu chưa chuẩn hóa (ví dụ EDRA và E-Dra).
3. **Tình trạng máy.** Bản catalog hiện tại có khoảng 260 sản phẩm trưng bày (Phong Vũ ghi "- Demo" trong tên, một số chỉ ghi trong URL; Phúc Anh ghi "Hàng trưng bày"). Web đang tự nhận diện theo tên và URL để gắn nhãn và không lấy máy trưng bày làm giá tốt nhất. Đề nghị một trường tình trạng máy (mới/trưng bày/đã sử dụng) để không phải đoán theo chữ.
4. **Mô tả và ảnh đúng sản phẩm.** Mô tả của CellphoneS phần lớn là banner khuyến mãi đã hết hạn; Hoàng Hà, FPT Shop có câu SEO kèm giá cũ; ảnh của các tin FPT Shop là logo hoặc banner trang. Web đang lọc khi hiển thị.
5. **Cập nhật catalog trên Neon.** Pipeline Gold hiện ghi vào `serving-db` của nhóm AI, chưa ghi vào `web_app`; catalog của web dừng ở bản chép 24/11 (giá mới nhất ghi nhận 01/11, FPT Shop 20/10). Cần chốt một trong hai hướng: pipeline ghi thêm vào các bảng `public` của `web_app`, hoặc web đọc `serving-db`. Hướng sau cần `serving-db` có nhóm model, giá của mọi tin đăng, lịch sử giá, nhà bán, cây danh mục và thông số đầy đủ.
6. **Lịch crawl và dữ liệu cũ.** Chốt tần suất cập nhật, cách đánh dấu tin ngừng bán và phân biệt mất dữ liệu do lỗi crawl với ngừng bán thật.

## 3. Kiểm tra bản nạp 16–17/12/2026

Đối chiếu chỉ đọc trên `web_app` ngày 17/12/2026: 34.327 sản phẩm, 27.907 tin đăng, 105.849 lần ghi nhận giá, giá mới nhất 16/12. Web đọc bản nạp mới không lỗi (534 request tới trang và API trên Render, không có lỗi 500). Các quy đổi ở mục 1 vẫn cần giữ.

| Điểm | Kết quả | Ảnh hưởng tới web |
| --- | --- | --- |
| Khóa | 26.299 sản phẩm của bản 20/11 giữ nguyên `product_key` | Tốt: giỏ, yêu thích, hội thoại cũ vẫn trỏ đúng |
| Sản phẩm không còn tin đăng | 6.420 sản phẩm không có dòng nào trong `product_listings` (5.165 của bản 20/11, 1.255 của bản 16–17/12); 6.349 trong số đó trùng `product_url` với một sản phẩm khác đang có tin đăng, tức pipeline tạo sản phẩm mới cho cùng trang nhà bán và để lại dòng cũ | 626/27.160 thẻ trên trang Sản phẩm hiện "0 nơi bán", có thẻ trùng tên với thẻ thật (ví dụ "Laptop HP 14 hc0028TU" có một thẻ 3 nơi bán và một thẻ 0 nơi bán); 3/6 mục yêu thích và 36/96 thẻ sản phẩm trong hội thoại đang trỏ vào các dòng này. Đề nghị cập nhật vào sản phẩm cũ theo `gold_key`/URL thay vì tạo dòng mới, hoặc xóa dòng không còn tin đăng |
| Độ phủ lần crawl mới | Khoảng 6.800/27.907 tin có giá từ 15/12; 176 tin FPT Shop không thấy lại từ 20/10 | Tin cũ được gắn nhãn "Dữ liệu cũ" |
| Ảnh FPT Shop | 469/471 sản phẩm FPT của bản 17/12 có ảnh đúng; còn 226 tin FPT đang hiện (176 tin cũ, 48 tin bản 16/12, 2 tin bản 17/12) mang ảnh logo/banner chung | Web vẫn bỏ ảnh dùng chung cho từ 20 tên trở lên (`CatalogIndex.siteImages`) và lấy ảnh cùng model; đối chiếu 25 sản phẩm FPT trên Render đều đúng |
| Tồn kho | `stock_status` vẫn chỉ `REPORTED`/`UNKNOWN`; trong lần crawl mới số lượng 0 ở 471/519 tin FPT Shop, 771/1.048 CellphoneS, 2.149/2.895 Phong Vũ | Từ 18/12 web không hiện và không dùng tồn kho; chỉ cần pipeline giữ nguyên các cột để API trả tham khảo |
| Giá 0 | 932/6.773 tin của lần crawl mới có `price_status = ZERO` | Hiện "Liên hệ nhà bán" |
| Tình trạng máy | Cột mới `condition` luôn là `New`, kể cả 571 tin Phong Vũ ghi "Demo" | Web vẫn nhận diện máy trưng bày theo tên và URL |
| Thông số | Sản phẩm CellphoneS mới vẫn kèm khoảng 20 trường kỹ thuật (`url_path`, `meta_title`, `small_image`…) | Web vẫn lọc |
| Mô tả | Mô tả có câu khuyến mãi: 772/778 CellphoneS, 922/2.895 Phong Vũ, 97/519 FPT Shop (bản 16–17/12) | Web vẫn bỏ câu quảng cáo |
| Danh mục, thương hiệu | Vẫn hai bộ danh mục (52 + 21); thương hiệu vẫn `E-DRA`/`E-Dra`/`EDRA` | Web vẫn gộp |

## 4. Kiểm tra web với DB ngày 18/12/2026

Web trên Render (bản ngày 18/12) đối chiếu chỉ đọc với `web_app`: 26.444 thẻ sản phẩm, cả 26.444 thẻ có nhà bán, tin đăng, giá khớp DB; không thẻ nào dùng tin cũ cùng link; khoảng 1.000 request tới trang và API không có lỗi 500. Web ẩn 6.488 sản phẩm không còn nơi bán (6.420 không có tin đăng, 68 có tin đã bị tin mới cùng nhà bán cùng link thay); mở mã cũ của 6.417 sản phẩm trong số đó thì chuyển sang sản phẩm mới.

### 4.1. Sản phẩm cùng model bị tách nhóm (FPT Shop nặng nhất)

Chỉ 402/26.444 thẻ có từ 2 nhà bán trở lên, nên phần so giá rất mỏng. FPT Shop có 303 nhóm có thương hiệu và mã máy nhưng chỉ 8 nhóm chung với nhà bán khác.

| Điểm | Số liệu |
| --- | --- |
| Nguyên nhân | Khóa nhóm (`product_groups.gold_key`) phụ thuộc danh mục của từng nhà bán, ngoài thương hiệu và mã máy. Mỗi nhà bán xếp danh mục một kiểu nên cùng một máy rơi vào nhiều nhóm |
| Mức độ | 636 model (cùng thương hiệu, mã máy) bị tách thành 1.321 nhóm; 235 model trong đó là FPT Shop tách khỏi nhà bán khác. 320 bộ (thương hiệu, mã máy, `configuration_signature`) giống hệt nhau nhưng vẫn có 669 dòng nhóm |
| Laptop | FPT Shop xếp laptop vào danh mục `laptops` (173), các nhà bán khác vào `laptop` (208); riêng cặp này tách 179 model |
| Ví dụ | HP 14-hc0028TU: nhóm 65728 (`laptop`: CellphoneS, Phúc Anh, Phong Vũ) và nhóm 74548 (`laptops`: FPT Shop). MSI MP242L có 3 nhóm theo 3 danh mục `computer_monitors`, `clearance_items`, `monitor`. Logitech C920E: `pc_components` (Phong Vũ) và `accessories` (Phúc Anh) |
| Đề nghị | Gom nhóm theo thương hiệu + mã máy đã chuẩn hóa (không phân biệt hoa thường), không đưa danh mục của nhà bán vào khóa nhóm; danh mục để phân loại, ánh xạ về một cây chung. Gom lại thì giữ `product_key` cũ để giỏ, yêu thích, hội thoại không mất liên kết |

Ngoài lệch danh mục, 20.370/27.907 tin đang bán (73%) có nhóm thiếu cả hãng lẫn mã máy (`SINGLE_LISTING`), nên không bao giờ gom với nhà bán khác: điện thoại không có mã máy kiểu laptop, CellphoneS 8.400/9.193 tin, Thuận Computer 1.351/1.427 tin. Ví dụ iPhone 17 Pro Max 256GB ở CellphoneS (70060), Hoàng Hà (70379), Phúc Anh (51910, 71133, 72353) là 5 nhóm riêng. Đề nghị gom điện thoại theo hãng + tên dòng máy + dung lượng (bỏ màu, bỏ chữ "Chính hãng…").

Từ 19/12/2026 web tạm gom thêm theo tên dòng máy và mã SKU trong tên (`NameMatching`, xem [architecture.md](architecture.md)), có các chốt chặn gom nhầm (khác hãng, khác mã máy kể cả mã một chữ cái như tivi TCL 75C655/75C69B, khác cấu hình, máy cũ/"Đã sử dụng", hàng combo, mã sau "dùng cho"). Số thẻ có từ 2 nhà bán tăng từ 402 lên khoảng 1.390 trên dữ liệu ngày 18/12. Pipeline gom đúng thì web bỏ bước này.

### 4.2. Các điểm dữ liệu khác

| Điểm | Số liệu | Web đang xử lý |
| --- | --- | --- |
| Dữ liệu cũ | 20.112/26.444 thẻ có giá ghi nhận quá 3 ngày; lần crawl mới chỉ phủ khoảng 6.800/27.907 tin | Gắn nhãn "Dữ liệu cũ" |
| Chưa có giá | 3.948 thẻ: Phong Vũ 2.106 (`ZERO`), CellphoneS 1.444, Thuận Computer 668 (giá NULL), Phúc Anh 91 | Hiện "Liên hệ nhà bán" |
| Nhiều quan sát hiện hành | 2.070 tin có hơn một snapshot `is_current = true` | Lấy quan sát mới nhất |
| Thiếu thương hiệu | 7.355 sản phẩm đang bán có `brand` rỗng (CellphoneS 6.393, Thuận Computer 941); không có thương hiệu thì không gom nhóm được | Không xuất hiện khi lọc theo thương hiệu |
| Giá đáng ngờ | Ốp lưng CellphoneS giá 9.000đ (giá gốc tới 220.000đ); 342 tin Phúc Anh có giá gốc thấp hơn giá bán; PC Thuận Computer 1,9 tỷ | Hiện theo dữ liệu |
| Sản phẩm không có tin đăng | 6.420 dòng `products` không có tin đăng nào, phần lớn trùng `product_url` với sản phẩm khác | Ẩn, chuyển mã cũ sang sản phẩm mới |
| Ảnh | 177 thẻ không có ảnh | Hiện biểu tượng danh mục |

### 4.3. Rà soát toàn bộ chức năng ngày 19/12/2026

Đối chiếu từng chào bán trên 24.829 trang sản phẩm với `product_listings` và snapshot mới nhất: giá, giá gốc, link, nhà bán đều khớp DB; số đếm bộ lọc, lọc giá, lọc nhà bán, sắp xếp theo giá và lịch sử giá (4.000 tin lấy mẫu) đều đúng. Các điểm còn lại nằm ở dữ liệu:

| Điểm | Số liệu | Web đang xử lý |
| --- | --- | --- |
| Giá lệch xa giữa nhà bán | 14 tivi ở Phong Vũ đắt gấp 1,5–3,4 lần nhà bán khác cùng model: Samsung 98DU9000 132.690.000đ (CellphoneS 39.390.000đ), LG 86QNED80TSA 66.490.000đ (CellphoneS 38.590.000đ). Phúc Anh: MSI Prestige N16 Flip C1XMT-017VN 222.290.000đ (CellphoneS, Phong Vũ, FPT Shop đều 139.990.000đ), LG Gram Book 15U50U-G.AV55A5 37.990.000đ (Phong Vũ 23.490.000đ) | Hiện theo dữ liệu; giá tốt nhất là giá thấp nhất nên không bị kéo lên |
| Giá gốc sai | Thuận Computer: tản nhiệt Thermalright Levita Vision 360 giá 4.690.000đ, giá gốc 53.900.000đ (giảm 91%). 367 tin có giá gốc gấp hơn 2 lần giá bán (Phong Vũ 219, CellphoneS 119, Phúc Anh 26) | Hiện giá gốc gạch ngang khi lớn hơn giá bán |
| Thương hiệu "Hãng khác", "Khác" | Tivi TCL đời 2026 ở CellphoneS ghi "Hãng khác" (25 thẻ trong danh mục Tivi); PC CellphoneS, Alldocube cũng vậy | Hiện thành một mục "Hãng khác" trong bộ lọc; lọc TCL không ra các tivi này |
| Xếp nhầm danh mục | 46 giá treo màn hình nằm trong "Màn hình", 16 giá treo tivi trong "Tivi" | Hiện theo danh mục của dữ liệu |
| Một nhóm, cùng nhà bán, khác hàng | CellphoneS ghi cáp Orico H8CY-15-BK (1,5 m) và H8CY-30-BK (3 m) đều là "H8CY-10-BK"; nhóm của Phúc Anh gộp Apple Studio Display với bản Nano, Apple Watch Series 11 GPS với bản GPS 5G, Dell 15 DC15250 nhiều SKU khác giá | Trang so giá và trang nhà bán hiện mỗi nhà bán một dòng trong model nên tin còn lại chỉ mở được theo link trực tiếp |
| Cùng nhà bán đăng một hàng ở hai link | 729 tin trùng tên trong cùng nhóm, cùng nhà bán (ví dụ Phong Vũ iPhone 16 128GB: 21.990.000đ và 23.990.000đ; Thuận Computer PC ASUS Ryzen 7 5700X: 29.530.000đ và 29.720.000đ) | Lấy tin có giá, rẻ hơn |
| Mỗi nhà bán xếp cùng sản phẩm vào danh mục khác nhau | 244 model có tin ở nhiều danh mục: Phúc Anh xếp tivi vào "Cameras", Phong Vũ xếp tivi vào "Home Appliances", CellphoneS xếp router, card mạng vào "accessories", Phong Vũ xếp chuột vào "pc_components" | Model hiện trong mọi danh mục có tin của nó; thẻ ưu tiên mở sản phẩm cùng danh mục đang lọc |
| Thông số khác tên | Phong Vũ Galaxy S26 Ultra "(16GB/1TB)" nhưng thông số RAM ghi 12 GB; Phúc Anh ghi màn hình Xiaomi G34WQi là "32Inch" (đúng là 34 inch) | Cấu hình đọc thông số trước tên nên thẻ ghi RAM 12 GB |
| Giá nhảy bất thường | Phúc Anh máy chủ Dell R760xs 4510: 119.000.000đ → 399.000.000đ, R760 4510: 199.000.000đ → 399.000.000đ (16/12) | Hiện theo dữ liệu, lịch sử giá ghi đúng các mốc |

## 5. Dữ liệu web gửi lại

`app.events` lưu sự kiện hành vi (xem [tracking-events.md](tracking-events.md)); chưa có worker gửi cho nhóm dữ liệu. Trước khi tích hợp cần thống nhất: dùng UUID của web làm `source_event_id` để chống trùng, ánh xạ mã sản phẩm/tin đăng, xác nhận tiếp nhận để cập nhật `synced_at`, chính sách lưu trữ và lọc thông tin cá nhân trong từ khóa tìm kiếm.

Tham chiếu: [database.md](database.md), [sơ đồ schema](diagrams/schema-decimal.drawio).
