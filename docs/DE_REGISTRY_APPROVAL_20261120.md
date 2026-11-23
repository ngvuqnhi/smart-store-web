# DRAFT — DE Approval: AI Recommendation Data Contract

**Trạng thái:** DRAFT — chờ DE sign-off  
**Ngày soạn:** 20/11/2026  
**Phạm vi:** dữ liệu Gold dùng cho AI recommendation; AI service đọc PostgreSQL serving store, không kết nối trực tiếp Ozone/Iceberg.  
**Gold sample:** `ai_recommendation_laptops_sample_20261120.json`  
**Gold table/snapshot mẫu:** `gold_v1_local.gold_v1_prod_20261118_r2.publication_v1` / `3270673884061562355`  
**Silver source snapshot:** `2406937415074480924`

> Đây là bản đề xuất để DE duyệt. Các mục bên dưới chưa có hiệu lực cho đến khi người có thẩm quyền ghi quyết định, ngày và phạm vi áp dụng.

## 1. Mô hình serving và truy nguyên dữ liệu

### Đề xuất

- AI service truy vấn PostgreSQL serving store (read model), không truy cập trực tiếp Ozone/Iceberg.
- Sau mỗi Gold publish, sync job đọc full JSON export, parse dữ liệu theo registry đã duyệt, rồi cập nhật các bảng `product`, `offer`, `attribute`.
- Ghi kèm `gold_snapshot_id`, `source_snapshot_id`, `observed_at` (UTC) và `registry_version` đã áp dụng.
- `gold_snapshot_id` là Iceberg snapshot của Gold publication; `source_snapshot_id` là snapshot Silver nguồn. Không dùng hai ID này thay thế cho nhau.
- Nếu Gold publish chưa có cadence cố định, không đặt TTL cache theo lịch giả định. Nội dung tư vấn ghi: “Giá được quan sát lúc `<observed_at UTC>` trong Gold snapshot `<gold_snapshot_id>`.”
- Chưa xác nhận Iceberg snapshot retention. Không cam kết có thể đọc lại snapshot sau một khoảng thời gian nếu ops chưa xác nhận retention/expiration policy.

### DE / Ops quyết định

- APPROVE PostgreSQL là serving store cho AI.
- APPROVE — sync chạy sau khi Gold publish thành công.
- Cadence Gold đã xác nhận (nếu có): `____________________________`
- Vị trí/đường dẫn export mà sync job được phép đọc: `____________________________`
- Chính sách lưu snapshot đã xác nhận (nếu có): `____________________________`
- Người duyệt / ngày: `____________________________`

## 2. A1 — Registry map specification theo nguồn

### Đề xuất

- Registry khóa theo cặp `(source, spec_name)`, không map chỉ theo `spec_name` chung giữa mọi retailer.
- Chỉ bật filter số với mapping đã được duyệt rõ ràng về attribute chuẩn, cú pháp parse và đơn vị đầu ra. Mapping chưa duyệt hoặc chưa quan sát trong mẫu không được dùng để lọc.
- `value_type` không đủ tin cậy để quyết định kiểu dữ liệu. Parser phải kiểm tra nội dung và đơn vị theo từng mapping.
- Nếu nhiều trường cùng map vào một attribute nhưng giá trị mâu thuẫn, attribute đó được đánh dấu mơ hồ và bỏ filter; không tự chọn theo thứ tự trường hoặc ưu tiên nguồn khi chưa có quy tắc được duyệt.
- File mẫu hiện chỉ có thông số laptop từ Phúc Anh và CellphoneS. Mapping của nguồn khác chỉ duyệt sau khi có dữ liệu mẫu và bằng chứng tương ứng.
[APPROVE]
### Các mapping cần DE quyết định

Mỗi dòng cần chọn `FILTERABLE`, `DISPLAY_ONLY`, `DO_NOT_MAP` hoặc `DEFER`; điền parser, đơn vị, phạm vi và bằng chứng.

| Source | `spec_name` | Attribute chuẩn đề xuất | Parse / đơn vị / phạm vi | Quyết định DE | Ghi chú / bằng chứng |
|---|---|---|---|---|---|
| phucanh | `Dung lượng RAM` | `ram_gb` |  |  |  |
| phucanh | `Bộ nhớ RAM` | `ram_gb` |  |  | Có thể mâu thuẫn với trường RAM khác; quy tắc khi khác giá trị: DISPLAY_ONLY |
| phucanh | `Hỗ trợ RAM tối đa` | `max_ram_gb` |  |  | Display-only được đề xuất |
| phucanh | `Loại RAM` | `ram_type` |  |  |  |
| phucanh | `Tốc độ CPU` | `cpu_base_ghz` |  |  | Không map sang số luồng |
| phucanh | `Số luồng` | `cpu_threads` |  |  |  |
| phucanh | `Dung lượng ổ cứng` | `storage_gb` |  |  | Chốt TB → GB: ×1000 hay ×1024: 1024 |
| phucanh | `Kích thước` | Không map màn hình |  |  | Kích thước tổng thể, không phải kích thước màn hình |
| cellphones | `laptop_ram` | `ram_gb` |  |  |  |
| cellphones | `laptop_cpu` | `cpu_family` |  |  | Display-only được đề xuất |
| cellphones | `cpu` | `cpu_details` |  |  | KDISPLAY_ONLY |
| cellphones | `product_weight` | `weight_kg` |  |  |  |
| cellphones | `display_size` | `display_size_inch` |  |  |  |
| cellphones | `battery` | `battery_wh` |  |  | Giá trị chỉ có giờ không được đổi sang Wh |
| cellphones | `hdd_sdd` | `storage_gb` |  |  | Chỉ map đúng tên nguồn này sau khi xác nhận |
| Other source: ______ | ______ | ______ |  |  | Cần sample/evidence |
| Other source: ______ | ______ | ______ |  |  | Cần sample/evidence |
| Other source: ______ | ______ | ______ |  |  | Cần sample/evidence |
| Other source: ______ | ______ | ______ |  |  | Cần sample/evidence |

## 3. A2 — Sentinel và dữ liệu không xác định

### Đề xuất

Không có danh sách sentinel chuẩn từ pipeline. Nhận diện sentinel theo `(source, spec_name)` và kiểu dữ liệu mong đợi; không áp dụng một giá trị như `SMS` cho toàn bộ specs. Các giá trị quan sát trong mẫu gồm `Đang cập nhật`, `Hãng không công bố`, `-`, `no_selection`; riêng `SMS` chỉ thuộc trường `smember_sms`, trường này được đề xuất bỏ qua. Giá trị parse không chắc chắn, HTML không xử lý được, hoặc kiểu dữ liệu không khớp thì đánh dấu `UNKNOWN`, không dùng cho filter.  

### DE quyết định

- [ ] APPROVE  [ ] DEFER  [ ] REJECT — sentinel được quản lý theo source/spec.
- Ngoại lệ hoặc sentinel cần bổ sung: `____________________________`
- Người duyệt / ngày: `____________________________`

## 4. A3 — Eligibility của offer, giá và tồn kho

### Đề xuất bảo thủ cho adapter/demo

Offer chỉ vào recommendation pool nếu **tất cả** điều kiện đúng:

- `is_current = TRUE`
- `price_status = OK`
- `price` parse được và `price > 0`
- `buying_options` có `FIXED_PRICE`
- `stock_quantity > 0`

`price_status = ZERO` hoặc `price = 0`: không hiển thị như giá bán công khai, không đưa offer đó vào pool có giá. Quan sát website cho thấy có trường hợp tạm hết hàng hoặc cần liên hệ; Gold không phân biệt chắc chắn hai trường hợp này. `stock_quantity = 0` không được trình bày là còn hàng. Giữ nguyên dữ liệu nguồn để audit, không tự suy đoán giá hoặc tồn kho.

`stock_status = REPORTED` chỉ cho biết số lượng khác null đã được ghi nhận; không tự chứng minh nguồn tồn kho đã được kiểm chứng. `FIXED_PRICE` nằm trong `buying_options`, không phải giá trị của `price_status`.

### DE quyết định

- APPROVE — điều kiện offer ở trên.

## 5. A4 — Rating và review count

### Đề xuất cho demo

Không dùng `rating_value`, `normalized_rating` hoặc `review_count` để lọc, xếp hạng hay giải thích recommendation. Trong mẫu, `normalized_rating` null và `rating_scale_status = UNVERIFIED`; rating thiếu trên nhiều sản phẩm và ngữ nghĩa `review_count` chưa được xác nhận. Chỉ xem xét bật lại sau khi DE duyệt thang đo, độ phủ tối thiểu và cách xử lý sản phẩm thiếu rating.

### DE quyết định

- APPROVE 

## 6. A5 — Múi giờ `observed_at`

### Contract dữ liệu

Silver yêu cầu timestamp đầu vào có timezone, chuẩn hóa sang UTC rồi lưu timestamp không kèm offset; Gold Spark session dùng UTC. Vì vậy `observed_at` trong JSON được diễn giải là UTC. Khi hiển thị theo giờ Việt Nam, chuyển từ UTC sang Asia/Ho_Chi_Minh (UTC+7) đúng một lần.

- APPROVE — metadata export ghi `observed_at_timezone: UTC`.

## 7. A6 / OPEN-8 — Nhiều dòng cùng spec

### Quy tắc tạm thời

Gold lấy specs từ observation sản phẩm được chọn là hiện hành/latest của listing; spec row không có `observed_at` riêng để adapter chọn bản mới nhất. Không có rule nghiệp vụ ưu tiên source hoặc chọn giữa các giá trị mâu thuẫn. Adapter fail-closed: nhiều giá trị khác nhau cho cùng product/attribute thì đánh dấu mơ hồ và bỏ filter.

- [ ] APPROVE dùng quy tắc tạm trên.


## 8. C1 — Product identity và cách trình bày

### Đề xuất cho demo

- Dùng `dim_product.product_key` làm product ID.
- Dùng `product_listing.listing_key` làm offer/listing ID.
- Nối offer về sản phẩm qua `product_listing.product_key` (`product_key` không phải `listing_key`).
- Không dùng `dim_product_group` để gộp khi identity còn `PROVISIONAL`.
- Cùng model ở nhiều retailer có thể xuất hiện thành các sản phẩm riêng; không tuyên bố đó là cùng một sản phẩm chuẩn.

- APPROVE C1 cho demo.

## 9. C2 — Sign-off rà soát dữ liệu mẫu

Không có bằng chứng trong pipeline rằng file mẫu đã được rà soát cho demo công khai. Trước khi phát hành công khai, kiểm tra tối thiểu: thông tin cá nhân, link nội bộ/không công khai, credentials/token, dữ liệu giá nội bộ và nội dung mô tả bất thường. Ghi rõ scope được duyệt; sign-off cho test nội bộ không tự động cho phép demo công khai.

- File: `ai_recommendation_laptops_sample_20261120.json`
- Gold snapshot ID: `3270673884061562355`
- SHA-256 file sau khi rà soát: `____________________________`
- Scope:demo công khai
- Kết quả: APPROVE

## 10. Phiên bản registry và tiêu chí tích hợp

- Registry version được DE duyệt: `20112026`
- Ngày hiệu lực: `20/11/2026`
- Sync job ghi `registry_version` đã áp dụng cùng metadata snapshot vào PostgreSQL.
- Bộ 77 test trong repo AI là tiêu chí của phía AI; cần chạy tại repo AI sau khi tích hợp parser/sync/adapter. Bộ test này không nằm trong repo pipeline.
- Chỉ bật filter số cho mapping `APPROVE` có parse rule và đơn vị rõ ràng; `DEFER`/`REJECT` luôn fail-closed.
