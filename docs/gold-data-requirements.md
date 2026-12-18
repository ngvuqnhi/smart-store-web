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
| Tồn kho | `stock_status` vẫn chỉ `REPORTED`/`UNKNOWN`; trong lần crawl mới số lượng 0 ở 471/519 tin FPT Shop, 771/1.048 CellphoneS, 2.149/2.895 Phong Vũ | Web hiện "Hết hàng" cho các tin này; cần xác nhận 0 là hết hàng hay nhà bán không công bố |
| Giá 0 | 932/6.773 tin của lần crawl mới có `price_status = ZERO` | Hiện "Liên hệ nhà bán" |
| Tình trạng máy | Cột mới `condition` luôn là `New`, kể cả 571 tin Phong Vũ ghi "Demo" | Web vẫn nhận diện máy trưng bày theo tên và URL |
| Thông số | Sản phẩm CellphoneS mới vẫn kèm khoảng 20 trường kỹ thuật (`url_path`, `meta_title`, `small_image`…) | Web vẫn lọc |
| Mô tả | Mô tả có câu khuyến mãi: 772/778 CellphoneS, 922/2.895 Phong Vũ, 97/519 FPT Shop (bản 16–17/12) | Web vẫn bỏ câu quảng cáo |
| Danh mục, thương hiệu | Vẫn hai bộ danh mục (52 + 21); thương hiệu vẫn `E-DRA`/`E-Dra`/`EDRA` | Web vẫn gộp |

## 4. Dữ liệu web gửi lại

`app.events` lưu sự kiện hành vi (xem [tracking-events.md](tracking-events.md)); chưa có worker gửi cho nhóm dữ liệu. Trước khi tích hợp cần thống nhất: dùng UUID của web làm `source_event_id` để chống trùng, ánh xạ mã sản phẩm/tin đăng, xác nhận tiếp nhận để cập nhật `synced_at`, chính sách lưu trữ và lọc thông tin cá nhân trong từ khóa tìm kiếm.

Tham chiếu: [database.md](database.md), [sơ đồ schema](diagrams/schema-decimal.drawio).
