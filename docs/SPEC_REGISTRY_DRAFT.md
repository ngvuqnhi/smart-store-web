# Draft registry spec_name → attribute (laptop, theo nguồn)

Trạng thái: **Registry v20112026 được DE PHÊ DUYỆT (20/11/2026)** — xem
`docs/DE_REGISTRY_APPROVAL_20261120.md`: A1 (mapping), A3 (eligibility), A4 (bỏ
rating), A5 (UTC), C1 (product_key) và C2 (sign-off mẫu, scope demo) đã
APPROVE; **A2 (sentinel theo source/spec) và A6 (quy tắc nhiều dòng spec)
chưa được tick**, các trường ops §1 (cadence, đường dẫn export, retention,
người duyệt/ngày) vẫn để trống. Bản gốc do AI soạn 20/11/2026.
Cơ sở: quan sát trên `ai_recommendation_laptops_sample_20261120.json`
(5.833 dòng spec, 100 laptop; phucanh 50 + cellphones 50).

DE đã xác nhận (A1): trong Gold mẫu `attribute_key` null 100%, chưa có canonical
mapping; registry theo cặp `(source, spec_name)` là hướng bắt đầu; giữ các khái niệm
riêng biệt (vd `Số luồng` ≠ `Tốc độ CPU`).

Quy tắc sử dụng (fail-closed, theo quyết định OPEN-8):
1. Chỉ map tên đã quan sát trong mẫu; tên chưa thấy → không map.
2. Nhiều tên cùng map về 1 attribute và giá trị khác nhau → attribute = *mơ hồ*, bỏ filter.
3. Giá trị là sentinel (dưới) hoặc parse không được → *không xác định*, không bịa.
4. Không tin `value_type` (dòng `number` chứa cả "True"/"False" — 255 dòng trong mẫu).

## Sentinel quan sát được (không có danh sách chuẩn từ pipeline)

| Giá trị | Nguồn | Ghi chú |
|---|---|---|
| `Đang cập nhật` | phucanh | 13 dòng (Hỗ trợ RAM tối đa, Tính năng đặc biệt…) |
| `Hãng không công bố` | phucanh | 25 dòng |
| `-` | cellphones | 40 dòng (nhiều trường accessory) |
| `no_selection` | cellphones | 50 dòng (trường `macbook_anh_bao_mat` — default, không phải giá trị) |
| `SMS` | cellphones | **CHỈ trong trường `smember_sms`** — sentinel theo tên trường, không phải toàn cục; bỏ hẳn trường này |

## Bảng map — phucanh

| spec_name | attribute | Parse | Ghi chú |
|---|---|---|---|
| `Dung lượng RAM` | `ram_gb` | số đầu tiên trước GB/Gb | `"32GB (Onboard)"` → 32; `"16Gb (2x8Gb)"` → 16 |
| `Bộ nhớ RAM` | `ram_gb` (thứ hai) | số đầu tiên | `"16Gb DDR5 5600"` → 16; **xung đột với `Dung lượng RAM` → mơ hồ** |
| `Hỗ trợ RAM tối đa` | `max_ram_gb` | số đầu tiên; sentinel `Hãng không công bố` | hiển thị, không filter |
| `Loại RAM` | `ram_type` | chuỗi (DDR5/LPDDR5x…) | hiển thị |
| `Khe cắm RAM` | `ram_slots` | chuỗi | hiển thị; sentinel có |
| `Tốc độ Bus RAM` | `ram_bus_mhz` | số | hiển thị |
| `Bộ VXL` | `cpu_model` | chuỗi | hiển thị |
| `Mã CPU`, `Dòng CPU` | `cpu_code`, `cpu_family` | chuỗi | hiển thị, phụ |
| `Tốc độ CPU` | `cpu_base_ghz` | số + GHz | **KHÔNG phải `Số luồng`** |
| `Số lõi CPU` | `cpu_cores` | `"16 Cores"` → 16 | hiển thị |
| `Số luồng` | `cpu_threads` | `"16 Threads"` → 16 | hiển thị |
| `Card đồ họa` | `gpu_model` | chuỗi | hiển thị |
| `Card tích hợp` | `gpu_class` | `"VGA onboard"`→integrated, `"VGA Nvidia/AMD"`→dedicated | hiển thị |
| `Card màn hình` | `gpu_vendor` | chuỗi | hiển thị, phụ |
| `Dung lượng ổ cứng` | `storage_gb` | `"512GB"` → 512; `"1TB"` → **1024** (binary, DE xác nhận v20112026) | filter được |
| `Loại ổ cứng` | `storage_type` | chuỗi | hiển thị |
| `Ổ cứng` | (bỏ) | — | trùng nội dung `Dung lượng ổ cứng` dạng verbose |
| `Kích thước màn hình` | `display_size_inch` | số đầu tiên | `"16 inch WUXGA"` → 16 |
| (không map) `Kích thước` | — | — | là **kích thước tổng thể (dimensions)**, KHÔNG phải màn hình — dễ nhầm |
| `Thông số pin` | `battery_wh` | `"50WHrs, 3S1P, 3-cell"` → 50; `"3 cell"` → không xác định | filter được |
| `Trọng lượng` | `weight_kg` | `"1,7 Kg"` → 1.7 (dấu phẩy VN); `"Weight: 3.40 lb (1.54 kg)"` → 1.54 (lấy kg trong ngoặc, không đổi lb) | filter được |
| `Bảo hành` | `warranty_text` | chuỗi | hiển thị |
| `Màn hình cảm ứng` | `touch` | Có/Không | hiển thị |
| `Công nghệ màn hình` | `display_panel` | chuỗi | hiển thị |

## Bảng map — cellphones

| spec_name | attribute | Parse | Ghi chú |
|---|---|---|---|
| `laptop_ram` | `ram_gb` | `"16GB"` → 16 | giá trị sạch nhất trong mẫu |
| `laptop_loai_ram` | `ram_type` | chuỗi | hiển thị |
| `laptop_so_khe_ram` | `ram_slots` | chuỗi verbose | hiển thị |
| `laptop_cpu` | `cpu_family` | chuỗi (`Intel Core i5`) | hiển thị |
| `cpu` | `cpu_details` | chuỗi | hiển thị, chứa cores/threads/GHz |
| `macbook_dong_cpu` | `cpu_model` | **chỉ MacBook** (`Chip Apple M5 Pro`) | MacBook trong mẫu là 2 máy |
| `macbook_so_nhan_cpu` | `cpu_cores` | chỉ MacBook; có dòng dính HTML (`<br><p...>`) → strip + parse | |
| `macbook_gpu` | `gpu_model` | chỉ MacBook; có dính HTML | |
| `macbook_thoi_luong_pin` | `battery_hours` | `"24 giờ"` → giờ, **KHÔNG phải Wh** — attribute riêng | |
| `vga` | `gpu_model` | chuỗi | hiển thị |
| `laptop_filter_gpu` | `gpu_filter` | chuỗi | hiển thị, phụ |
| `hdd_sdd` | `storage_gb` | `"1TB"`, `"512GB"` — **tên nguồn bị typo (`sdd`)**, map đúng tên typo | filter được |
| `display_size` | `display_size_inch` | `"15.6 inches"` → 15.6 | filter được |
| `display_type` | `display_panel` | chứa nits/độ phủ màu; có dính HTML → strip | hiển thị |
| `battery` | `battery_wh` | `"42WHrs, 3S1P, 3-cell Li-ion"` → 42; `"Lithium-ion"` → không xác định | filter được |
| `product_weight` | `weight_kg` | `"2.1 kg"` → 2.1 | filter được |
| `warranty_information` | `warranty_text` | chuỗi | hiển thị |

## Không map (bỏ qua hẳn)

`flash_sale_from`, `short_description_show_time`, `small_image`, `image`, `meta_image`,
`url_key`, `product_id`, `status`, `is_imported`, `visibility`, `tax_vat` (value
"True" nhưng là cờ thuế, không phải số đo), `smember_sms`, `basic`, `product_state`,
`product_condition` (trùng `condition` trong listing), `loaisp`, `mobile_accessory_type`,
các trường `macbook_anh_bao_mat`/`macbook_anh_dong_chip`/`macbook_anh_intelligence`
(default `no_selection`, không phải thông số).

## Listing → offer (adapter)

- Offer hợp lệ (bảo thủ, theo DE A3): `is_current = TRUE` **và** `price_status = OK`
  **và** `price` parse được số nguyên > 0 **và** `stock_quantity > 0`.
- 13 dòng `price_status=ZERO` + 41 dòng `stock_quantity=0` trong mẫu → loại khỏi pool.
- **Ngữ nghĩa stock=0 / price=0 chưa được DE xác nhận** (A3) — adapter quyết định tạm,
  chờ DE xác nhận trước khi nới.
- `price` là string (`"114990000.0000"`) → parse int, chỉ nhận dạng thuần số.
- `observed_at` **là UTC** (DE A5): lưu/ghi metadata UTC; hiển thị VN đổi sang UTC+7,
  không cộng giờ vào dữ liệu.

## Rating (DE A4)

Bỏ điểm rating VÀ số review khỏi nội dung tư vấn: `rating_scale_status=UNVERIFIED` 100%,
`normalized_rating=null` 100%, ngữ nghĩa `review_count` chưa xác minh. Chỉ dùng lại khi
DE xác nhận cách diễn giải.

## Product identity (DE C1)

Dùng `product_key` (qua `product_listing.listing_key`) làm product_id; **không dùng
`dim_product_group`** (97/97 PROVISIONAL). Cùng model nhiều retailer = các "sản phẩm"
riêng trong demo — cần DE xác nhận cách trình bày này chấp nhận được.

## Danh mục DE cần DUYỆT trước khi bật filter số

1. Bảng map trên (đặc biệt: TB → **×1024 (DE đã xác nhận)**; `hdd_sdd`; 2 trường RAM phucanh; `Kích thước` ≠ màn hình).
2. Danh sách sentinel (trên là quan sát, chưa phải chuẩn).
3. Ngữ nghĩa `stock_quantity=0` và `price_status=ZERO`.
4. Cho phép hiển thị `review_count` hay không (hiện: bỏ).
5. Cách trình bày product_key trực tiếp (C1) và sign-off rà soát dữ liệu mẫu (C2).

## Implementation check (20/11/2026; không thay cho DE sign-off)

Registry được nạp bởi `src/shopping_workflow/gold/parser.py` và dùng trong
`sync.py` trước khi ghi EAV vào PostgreSQL. Chạy thật trên sample 100 laptop:
1.685 thuộc tính được ghi; 1.598 `ok`, 3 `ambiguous` (display_panel=1,
gpu_model=2), 84 `missing`, 0 `unparseable`. Các giá trị ambiguous bị loại
khỏi `GoldPgRepository`/cards vì adapter chỉ trả `value_status='ok'`.

Sync + PG integration tests chạy thành công trên PostgreSQL Docker local;
CLI `--repository gold` trả cards từ PG (`metadata.source=gold_pg`,
`is_mock=false`). Đây là smoke test kỹ thuật của draft, **không** xác nhận
mapping nghiệp vụ, không bật registry cho production và không thay checklist
DE phía trên. Export hiện thiếu `gold_snapshot_id`; `sync_run` không thể ghi
Gold publication ID cho sample này.
