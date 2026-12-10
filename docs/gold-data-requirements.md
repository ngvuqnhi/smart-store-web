# Yêu cầu dữ liệu với nhóm dữ liệu

Tài liệu ghi lại cách web đang hiểu dữ liệu catalog do pipeline ghi vào các bảng `public` và các điểm cần nhóm dữ liệu xác nhận hoặc xử lý. Số liệu lấy từ bản catalog chép sang Neon ngày 24/11/2026 (26.299 sản phẩm, 6 nhà bán). Các quy đổi của web nằm tập trung ở `CatalogRepository`, `ProductConfig`, `ProductContent` để điều chỉnh nhanh khi có xác nhận.

## 1. Giả định web đang dùng

| Chủ đề | Cách web xử lý | Cần xác nhận |
| --- | --- | --- |
| Tình trạng hàng | `stock_status` chỉ có `REPORTED`/`UNKNOWN`. `REPORTED` + `stock_quantity > 0` là còn hàng, `= 0` là hết hàng, còn lại là chưa rõ; `is_pre_order` là đặt trước. Giá trị `IN_STOCK`/`LOW_STOCK`/`OUT_OF_STOCK` nếu pipeline ghi sẵn thì giữ nguyên | Phong Vũ báo số lượng 0 cho khoảng 9.500 tin đăng: 0 nghĩa là hết hàng hay không công bố số lượng |
| Giá | `price = 0` hoặc `price_status = ZERO` (khoảng 4.400 tin) là chưa có giá. `product_catalog_current.min_price` tính cả giá 0 nên web tự tổng hợp từ bảng gốc | Quy ước giá 0 |
| Cờ `is_active`/`is_current` | Là cờ chất lượng của bản Gold (quan sát hợp lệ, đã xác minh, không xung đột, phân loại được), không phải trạng thái bán; web không lọc theo cờ này | Đã xác nhận |
| Danh mục | Hai bộ danh mục cùng tồn tại: cấu hình (`CONFIGURED_UNVERIFIED`) và gốc của nhà bán (`UNKNOWN`). Web gộp mục trùng tên tiếng Việt, chỉ bỏ danh mục ngừng dùng | Ánh xạ danh mục gốc sang danh mục cấu hình; có sản phẩm xếp nhầm danh mục |
| Thông số | Hầu hết dòng `product_specifications` là trường kỹ thuật của trang gốc (`url_path`, `meta_title`…). Web chỉ hiện dòng có `attribute_key` hoặc tên đọc được; dịch mã CellphoneS theo danh sách cho phép | Chuẩn hóa tên thuộc tính và đơn vị |
| Bảo hành | Đọc các thông số `warranty_information`, `Bảo hành`, `Bảo hành chi tiết`, `Thời gian bảo hành` của từng tin đăng (hơn 3.000 sản phẩm có dữ liệu) | Một trường bảo hành chuẩn cho mọi nguồn; một số tin FPT Shop lấy nhầm chân trang làm tên thông số |
| Cấu hình | RAM, ổ cứng đọc từ thông số (`Dung lượng RAM`, `laptop_ram`, `Ổ cứng`, `Bộ nhớ trong`…), thiếu thì từ tên; khoảng một nửa laptop có thông số RAM | Thông số cấu hình đầy đủ hơn |

## 2. Yêu cầu với pipeline

1. **Khóa ổn định giữa các lần nạp.** Lần nạp ngày 20/11 cấp lại toàn bộ khóa. Web lưu mã tin đăng, sản phẩm, danh mục trong giỏ, yêu thích, lịch sử đề xuất, hội thoại và sự kiện. Đổi khóa có thể làm mất liên kết; tái sử dụng khóa còn có thể khiến dữ liệu cũ trỏ nhầm sang sản phẩm khác. Lưu mã dạng chữ và bỏ FK không giải quyết rủi ro này. Đề nghị upsert theo khóa tự nhiên (`gold_key`), không reset bộ đếm khóa (`RESTART IDENTITY`), có ánh xạ chuyển khóa khi bắt buộc thay đổi. Tin ngừng bán cần cờ vòng đời riêng đã thống nhất với web; `is_active` hiện là cờ chất lượng và web không dùng để ẩn tin.
2. **Gom model đúng.** Không gom hai cấu hình khác nhau vào một `product_group_key`; gom theo mã máy đầy đủ. Web hiện tự tách nhóm lẫn cấu hình (RAM/ổ cứng/CPU) và nhóm gom nhầm (một nhà bán xuất hiện hai lần trong nhóm). Phần lớn sản phẩm chưa tách được thương hiệu/mã máy nên chưa được gom; thương hiệu chưa chuẩn hóa (ví dụ EDRA và E-Dra).
3. **Tình trạng máy.** Bản catalog hiện tại có khoảng 260 sản phẩm trưng bày (Phong Vũ ghi "- Demo" trong tên, một số chỉ ghi trong URL; Phúc Anh ghi "Hàng trưng bày"). Web đang tự nhận diện theo tên và URL để gắn nhãn và không lấy máy trưng bày làm giá tốt nhất. Đề nghị một trường tình trạng máy (mới/trưng bày/đã sử dụng) để không phải đoán theo chữ.
4. **Mô tả và ảnh đúng sản phẩm.** Mô tả của CellphoneS phần lớn là banner khuyến mãi đã hết hạn; Hoàng Hà, FPT Shop có câu SEO kèm giá cũ; ảnh của các tin FPT Shop là logo hoặc banner trang. Web đang lọc khi hiển thị.
5. **Cập nhật catalog trên Neon.** Pipeline Gold hiện ghi vào `serving-db` của nhóm AI, chưa ghi vào `web_app`; catalog của web dừng ở bản chép 24/11 (giá mới nhất ghi nhận 01/11, FPT Shop 20/10). Cần chốt một trong hai hướng: pipeline ghi thêm vào các bảng `public` của `web_app`, hoặc web đọc `serving-db`. Hướng sau cần `serving-db` có nhóm model, giá của mọi tin đăng, lịch sử giá, nhà bán, cây danh mục và thông số đầy đủ.
6. **Lịch crawl và dữ liệu cũ.** Chốt tần suất cập nhật, cách đánh dấu tin ngừng bán và phân biệt mất dữ liệu do lỗi crawl với ngừng bán thật.

## 3. Dữ liệu web gửi lại

`app.events` lưu sự kiện hành vi (xem [tracking-events.md](tracking-events.md)); chưa có worker gửi cho nhóm dữ liệu. Trước khi tích hợp cần thống nhất: dùng UUID của web làm `source_event_id` để chống trùng, ánh xạ mã sản phẩm/tin đăng, xác nhận tiếp nhận để cập nhật `synced_at`, chính sách lưu trữ và lọc thông tin cá nhân trong từ khóa tìm kiếm.

Tham chiếu: [database.md](database.md), [sơ đồ schema](diagrams/schema-decimal.drawio).
