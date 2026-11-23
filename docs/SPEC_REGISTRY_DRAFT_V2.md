# SPEC_REGISTRY_DRAFT_V2 — mở rộng registry cho 5 danh mục mới (DRAFT, cần DE duyệt)

Ngày soạn: 23/11/2026 · Trạng thái: **PENDING DE APPROVAL** · File: `src/shopping_workflow/gold/registry_v2_draft.json`

## 0. Vị trí trong quy trình

- Registry hiện hành **vẫn là v20112026 (đã duyệt)** — production sync job mặc định chạy với file `registry.json`.
- `registry_v2_draft.json` là **bản dự kiến mở rộng** (119 mappings, 4 nguồn), soạn từ dump tham khảo `ai_recommendation_v2.json` (600 sản phẩm × 6 danh mục, DE cung cấp 23/11).
- **Chỉ chạy job với `--registry registry_v2_draft.json` khi preview/test nội bộ.**
- Sau khi DE tick checklist §5, AI rename draft → `registry.json`, bump version (đề xuất `20112026-v2`), cập nhật mirror 2 phía; job production mới chạy v2.
- Fail-closed không đổi: DE chưa duyệt thì 5 danh mục mới vẫn chỉ filter được `price_vnd`/`brand` — an toàn tuyệt đối, không bịa dữ liệu.
- **Sentinel mới (§1.4) chưa áp dụng trong draft hiện tại** (giữ nguyên danh sách sentinel v1 của phucanh/cellphones) để đảm bảo parse laptop KHÔNG ĐỔI SO VỚI V1 (đã verify: 10 dòng `ram_slots` laptop 'Không hỗ trợ' đang là OK — áp sentinel mới sẽ thành missing). DE quyết A2v2 → AI mới bật, kèm scoping theo category nếu cần.

## 1. Điều draft thay đổi so với v20112026

1. **Scoping theo category trong parser** (mới): entry mapping có thể khai `categories: [...]`; mapping chỉ áp dụng cho sản phẩm đúng danh mục. Lý do: một `(source, spec_name)` trùng tên mang nghĩa khác theo danh mục — ví dụ phucanh `Độ phân giải` là *màn hình* (monitor) nhưng là *DPI in* (office), là *DPI chuột* (gaming). Entry v1 không có `categories` → vẫn áp dụng mọi danh mục (backward-compatible, đã verify: parse laptop trên v2 không đổi bộ filter laptop: RAM 49, storage 49, weight 100, pin 42, kích thước màn 100, CPU model 52).
2. **Rule parse mới** (đều có bằng chứng giá trị thật trong dump):
   - `first_hz` — `Tần số quét` '120Hz'/'240Hz'; giá trị khoảng '48 – 240Hz' để None (chọn min là sai max).
   - `first_ms` — `Thời gian đáp ứng` '1ms', '0,5ms' (dấu phẩy VN).
   - `first_nits` — `Độ sáng` '250cd/m2' (không khoảng trắng), '300 nits', '250 nit'.
   - `first_dpi` — `Độ phân giải tối đa` '4000 DPI', '600 x 600 dpi' → số đầu.
   - `first_w` — `TDP`/`Công suất nguồn yêu cầu` '65W', '750W' (không dính `Wh` pin).
   - `first_mbs` — SSD '560MB/s', '6300MB/s'.
   - `first_pages` — `Tốc độ in` 'Tốc độ in 34 trang/phút' → 34; '250 mm/giây' (cắt nhiệt) → None (không trộn đơn vị).
   - `first_key` — `Layout` '87 phím'.
   - `weight_kg` mở rộng gram: '60 gram'/'55±3g' → kg (gaming devices).
3. **Nguồn mới trong dump**: `hoanghamobile` (435 dòng spec), `thuancomputer` (134) — registry v1 không có 2 nguồn này; draft map các spec chính (monitor/gaming). CellphoneS trong dump là spec kiểu laptop/desktop tiếng Anh (đã map, scoping theo danh mục).
4. **Sentinel mới (phucanh)**: 'Chọn thêm', 'Chưa cập nhật', 'Không hỗ trợ', 'Option', 'NoOS', 'None Operating System' (desktop) — coi là thiếu dữ liệu, không phải giá trị.

## 2. Độ phủ dự kiến (đo bằng `build_load` trên dump 600 dòng, offline)

Số thuộc tính parse OK (v1 → v2 draft), theo danh mục:

| Danh mục | v1 OK | v2 OK | Tăng nhờ |
|---|---:|---:|---|
| laptop | 1599 | 1270 | v1 "thừa" do spec desktop/components tráo lẫn (v2 scoping làm sạch; bộ filter laptop giữ nguyên — xem §1) |
| desktop_computers | 1353 | 1545 | CPU turbo, RAM, ổ cứng, OS, AIO display |
| computer_components | 62 | 474 | CPU (cores/threads/clock/socket), GPU model, RAM, SSD read/write, TDP, case |
| computer_monitors | 79 | 647 | panel, refresh, response, nits, kích thước, độ phân giải |
| gaming_devices | 17 | 474 | kết nối, LED, pin, DPI, switch, keycap, layout |
| office_equipment | 83 | 515 | loại máy in, khổ giấy, chức năng, duplex, tốc độ in, độ ồn, ADF |

Ambiguous: chỉ còn 3 (cùng 3 dòng MacBook HTML cũ) — không phát sinh conflict mới.
Coverage theo attribute (sản phẩm có giá trị OK): monitor `display_panel` 98/100, `refresh_hz` 97, `response_ms` 100, `brightness_nits` 93; gaming `connection_type` 98, `connectivity_detail` 88, `mouse_dpi` 43; components `cpu_cores`/`threads`/`socket` theo §5 của dump; office `printer_type` 43, `paper_size` 94.

## 3. Thuộc tính MỞ Lọc theo danh mục (filter allowlist phía AI đã sẵn trong code)

- **computer_monitors**: `display_panel`, `display_resolution`, `refresh_hz` (min/max), `response_ms` (max), `brightness_nits` (min), `display_size_inch` + price/brand.
- **office_equipment**: `printer_type`, `paper_size`, `functions`, `duplex`, `has_adf`, `print_pages_min` (min), `noise_db` (max) + price/brand.
- **gaming_devices**: `connection_type` (text: "Có dây"/"Không dây"), `connectivity_detail`, `mouse_dpi` (min), `has_led`, `battery_type`, `material`, `weight_kg`, `polling_rate_hz` (min; coverage thấp 4/100 do giá trị '1K' chưa quy ước KHz — DE định nghĩa, mục G1) + price/brand.
- **computer_components**: `ram_type`, `ram_gb` (min), `ram_bus_mhz`, `storage_gb` (min), `storage_interface`, `ssd_read_mbs`/`ssd_write_mbs` (min), `cpu_cores`/`cpu_threads` (min), `cpu_base_ghz`/`cpu_turbo_ghz` (min), `gpu_model`, `cpu_socket`, `case_form_factor`, `cpu_tdp_w` (max), `process_node_nm` + price/brand.
- **desktop_computers**: `ram_gb` (min), `max_ram_gb`, `ram_type`, `storage_gb` (min), `storage_type`, `cpu_model`/`cpu_family`, `cpu_base_ghz`/`cpu_turbo_ghz` (min), `cpu_cores`/`cpu_threads` (min), `gpu_model`, `os`, `display_size_inch` (AIO), `weight_kg` + price/brand.

## 4. Vấn đề DE cần phán quyết (tick)

- [ ] **A2v2 — sentinel mới theo source** (§1.4): chấp nhận 'Chọn thêm', 'NoOS', 'None Operating System', 'Không hỗ trợ', 'Option', 'Chưa cập nhật' là "thiếu dữ liệu"? (phucanh + 2 nguồn mới).
- [ ] **A6v2 — 2 tên spec cùng chỉ 1 attribute** (components: `VXL đồ họa` và `Chip đồ họa` đều → `gpu_model`; nếu 1 sản phẩm có cả 2 mà giá trị khác nhau → AMBIGUOUS bỏ cả hai, không bình thường). Đồng ý?
- [ ] **G1 — polling rate '1K'/'Wired / Wireless Dual 1K'**: quy ước '1K' = 1000Hz không? Chưa quy ước thì những giá trị này parse None (fail-closed, đang hoạt động).
- [ ] **G2 — `Bộ nhớ Cache`**: đơn vị MB ('128 MB', '33MB') OK; có dòng hiệu điện thế '1.1V' cùng tên? (draft đã tách: `Hiệu điện thế` không map).
- [ ] **G3 — cache GPU '128 MB' (VRAM cache) lẫn CPU cache**: để chung `cpu_cache_mb` display-only, không filter — OK, hay tách attribute theo context?
- [ ] **G4 — `Dùng mực` (office) giá trị chứa giá mực ('2,600.000đ')**: draft để text display-only, KHÔNG filter (đơn vị tiền không cùng namespace `price_vnd`). OK?

## 5. Checklist duyệt (điền, ký)

- [ ] Đã đọc §1–§4; chấp nhận registry **20112026-v2** (hoặc ghi rõ mapping nào cần chỉnh). Người duyệt: ____________ Ngày: ____________
- [ ] Xác nhận: sau khi AI merge draft vào `registry.json` + bump version, pipeline DE chạy job **mặc định** (không cần `--registry`).
- [ ] A2v2 / A6v2 / G1–G4 (mục 4) đã tick và ghi kết luận.

## 6. Bằng chứng giá trị (mẫu, theo nguồn; n = số dòng trong dump)

- **phucanh monitor**: `Tấm nền` 'IPS/VA/OLED' (n=80), `Tần số quét` '120Hz/100HZ/240Hz' (80), `Thời gian đáp ứng` '1ms/5ms/0,5ms' (80), `Độ sáng` '250cd/m2/300cd/m2' (80), `Độ phân giải` 'Full HD (1920x1080)/2K (2560x1440)/4K' (80), `Nhu cầu` 'Màn hình gaming/văn phòng/đồ họa' (80).
- **phucanh office**: `Loại máy in` 'laser đen trắng/phun màu/laser màu' (43), `Khổ giấy` 'A4/A5/A3' (94), `Tốc độ in` '34 trang/phút, 40 trang A4/phút, 250 mm/giây' (56), `Độ ồn` '56–65 dB' (25), `Chức năng` 'In/Copy/Scan/Fax' (46).
- **phucanh components**: `Nhân CPU` '8/12/20 Cores' (20), `Socket` 'LGA 1700/AM5/LGA 1851' (26), `TDP` '35–350W' (13), `Tốc độ đọc (SSD)` '3000–6300MB/s' (15), `Chuẩn giao tiếp` 'NVMe PCIe/SATA3' (15).
- **phucanh gaming**: `Kết nối` 'Có dây/Không dây/USB+BT+2.4Ghz' (88), `Độ phân giải tối đa` '1200–4000 DPI' (39), `Loại Pin` 'Pin sạc/AA/AAA' (40), `Switch` 'Star Vector/Akko/...' (47).
- **desktop (phucanh + cellphones)**: `Bộ VXL` 'Core 5 210H/Ultra 7 265/Core i7 14700' (90), `Bộ nhớ RAM` '16GB (1x16GB) DDR5 5600' (90), `Hệ điều hành` 'Windows 11 Home/NoOS' (90), `Màn hình` (AIO) '23.8Inch FHD' (41); cellphones: `laptop_ram` '8–64GB', `bluetooth` '5.2–5.4', `wlan` 'Wi-Fi 6/6E'.
