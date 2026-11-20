# Gold layer contract — dữ liệu cho AI layer

Trạng thái: **draft, cập nhật 11/2026 theo Data Dictionary Gold Layer của DE
(9 bảng, Iceberg trên S3 catalog, stack mã nguồn mở).** Đây là yêu cầu cấu trúc
từ phía AI layer + các điểm cần DE xác nhận trước khi AI build adapter; các mục
`[OPEN]` là câu hỏi mở.

Bản draft trước (31/10, 6 bảng AI tự thiết kế: dim_product/fact_offer/
offer_current/fact_document/fact_chunk/dim_attribute_registry) đã được thay bằng
schema 9 bảng của DE. Phần **document/chunk bị defer** (AI chưa có data review/PDF)
— xem mục 6.

Mục đích: Gold cung cấp đúng các mẫu truy vấn mà `CatalogRepository` (adapter
AI) cần. DE không cần hiểu retrieval của AI; AI không đọc lớp raw/silver của
lakehouse — chỉ đọc Gold, đúng phạm vi category + hiện hành.

## 1. Tổng quan 9 bảng (theo Data Dictionary DE)

| # | Bảng | Chế độ | Role | AI dùng? |
|---|---|---|---|---|
| 1 | `dim_product` | current | 1 dòng = 1 sản phẩm (bản hiện tại) | ✅ đọc |
| 2 | `dim_retailer` | reference | Chiều nhà bán lẻ (thay `supplier_id` draft cũ) | ✅ đọc |
| 3 | `dim_category` | reference (cây, `path`/`level`) | Phân loại phân cấp | ✅ đọc (filter category) |
| 4 | `dim_date` | reference | Chiều thời gian | join theo `date_key`, không filter chính |
| 5 | `dim_product_specification` | EAV (product_key, spec_name → spec_value) | Thông số kỹ thuật | ✅ đọc (parse số) |
| 6 | `fact_product_listing` | **SCAD-2** (valid_from/valid_to/`is_current`) | Giá/kho per (product, retailer), 1 dòng current per cặp | ✅ đọc `WHERE is_current` |
| 7 | `fact_product_rating` | append theo ngày | Điểm rating + review_count, chuẩn hóa 0–5 | ✅ đọc (tham khảo) |
| 8 | `fact_webui_event` | transactional | Hành vi người dùng web | ❌ giai đoạn sau (feedback/CF) |
| 9 | `fact_recommended` | append | "Engine tạo đề xuất" | ❓ `[OPEN-5]` — thiết kế cũ, cần DE xác nhận |

Điểm thay đổi quan trọng so với draft 6 bảng:

- **Không có bảng `offer_current` riêng**: "hiện hành" nằm trên
  `fact_product_listing.is_current` + index `(is_current, product_key,
  retailer_key)`. Adapter đọc `WHERE is_current = TRUE`, không tự tính
  "latest per pair" từ history.
- **Spec tách ra bảng EAV** (`dim_product_specification`), thay vì MAP
  attributes trong `dim_product` như draft.
- **`product_key` (surrogate) là key ổn định** để nối các bảng — không phải
  `listing_id` (DE ghi rõ: listing_id có thể trùng giữa các source).
- `fact_product_listing` là **SCAD-2** → đã trả lời SCD question (draft
  `[OPEN-1]`): giữ lịch sử theo interval, không phải snapshot daily.

## 2. 3 mẫu truy vấn của AI (phạm vi đọc chặt)

| Method adapter | Truy vấn Gold |
|---|---|
| `list_products(category)` | `dim_product` (join `dim_category` theo `path LIKE '<branch>%'` hoặc category lá, `is_active = TRUE`) JOIN `fact_product_listing` (`WHERE is_current = TRUE`, offer hợp lệ: `price > 0`, `stock_quantity` đủ, `condition` phù hợp) JOIN `dim_product_specification` → pool nhỏ theo category |
| `get_products(product_ids)` | Point lookup `dim_product` + `fact_product_listing (is_current)` + spec theo các `product_key` |
| `get_documents(product_ids)` | **Deferred** — hiện trả về danh sách rỗng đúng format; khi có document/chunk (mục 6) mới điền |

Nguyên tắc đã giữ từ draft: query của advisor là **point/small-filter**
(vài chục–vài nghìn dòng theo category), **không phải aggregate trên lakehouse**;
ranking (RRF + attribute preference + soft intent) chạy trong code AI trên pool
đã đọc. Chỉ số cần DE cam kết: mẫu 1+2 trả về **< 1s** ở quy mô vài nghìn SKU.

## 3. Điểm cần DE quy ước (ảnh hưởng trực tiếp code adapter)

1. **EAV convention — `[OPEN-1]` (bắt buộc trước khi viết filter):**
   `spec_value` là STRING "chuẩn hóa". Cần quy ước chính xác:
   `"16"` hay `"16GB"` (giá trị + đơn vị tách hay gộp)? Có cam kết
   UNIQUE `(product_key, spec_name)`? Adapter parse số cho
   `min_ram_gb`, `weight_kg`… — không quy ước là filter **im lặng sai**
   (không crash, chỉ sai kết quả).
2. **`compare_direction` — `[OPEN-2]`:** schema không có hướng so sánh
   (weight = thấp tốt hơn, RAM = cao tốt hơn). Đề xuất: AI giữ mapping
   phía code cho 1 category (laptop); nếu DE muốn, thêm bảng registry nhỏ
   (draft `dim_attribute_registry` vẫn dùng được, chỉ thêm 1 bảng).
3. **Job MERGE / tính lại `is_current` — `[OPEN-3]`:** ai vận hành
   (Spark hay Flink), SLA cycle bao lâu? Đề xuất ≤ 1 ngày cho
   `fact_product_listing` (giá/kho là dữ liệu AI sống bằng nó).
4. **Đọc Gold — `[OPEN-4]`:** xác nhận adapter đọc bằng **PyIceberg
   (S3 catalog, credentials read-only, không JVM)**; endpoint/credentials
   cấp cho AI service? (Fallback nếu DE vận hành Trino: chỉ thay lớp
   adapter, tools không sửa.)
5. **`fact_recommended` — `[OPEN-5]`:** bảng này thuộc engine khuyến nghị
   cũ, có còn dùng không? Nếu DE cho deprecated/xóa khỏi phạm vi Gold của
   AI thì AI không đọc. Nếu sau này advisor AI là "engine đề xuất", đường
   ghi feedback là `fact_webui_event` (hành vi người dùng), không phải AI
   tự ghi Gold.
6. **Snapshot retention — `[OPEN-6]`:** Iceberg giữ snapshot ≥ 7 ngày để
   query "giá tại thời điểm tư vấn" trên `fact_product_listing`
   (valid_from/valid_to + snapshot).
7. **Rating text — `[OPEN-7]`:** `fact_product_rating` chỉ có điểm số +
   review_count, không có text review (thuộc phần defer, mục 6). Khi có
   text review, cần xác nhận quy tắc license/quyền sử dụng trước khi vào
   Gold.

## 4. Cách kiểm chứng trước khi build adapter

1. **Script đọc thử:** 1 script 10 dòng PyIceberg đọc
   `dim_product WHERE category = 'laptop'` qua S3 catalog test thành công
   (credentials thật) → loại rủi ro kết nối.
2. **EAV check:** dump 50 spec thật, chạy qua
   `retrieval/filters.py` → filter `min_ram_gb >= 16` đúng, parse không
   sai.
3. **Latency:** đo `list_products('laptop') + is_current` trên Gold thật,
   mục tiêu < 1s. Nếu vượt: bàn DE thêm pre-filter phía Gold (push hard
   constraints xuống query) hoặc cache ngắn hạn pool phía AI.
4. **Contract test:** adapter Gold thay `FixtureCatalogRepository`
   → chạy lại bộ **77 test offline hiện có (baseline 77/77, máy local
   Python 3.13, 11/2026) không sửa tools**. Test `get_documents` chạy
   với chế độ deferred (trả về rỗng) và được đánh dấu rõ, không cắt test
   qua loa.

## 5. Ranh giới không nằm trong Gold (thuộc AI service)

- Embedding vectors (sidecar, key theo `content_hash + model + task`) và
  index FTS/ANN; cache embedding. Khi cần ANN thật: LanceDB (embeddable,
  hợp stack open source) hoặc Qdrant — tùy chọn, chưa cần ở quy mô hiện tại.
- Session state, lịch sử hội thoại, SQLite hiện có.
- `fact_webui_event`: giai đoạn hiện tại **AI không ghi** bảng này; khi
  làm personalization/feedback loop mới bàn đường ghi.

## 6. Deferred: document / chunk (RAG)

Đề xuất 2 bảng `fact_document` (text sạch, append-only, provenance) và
`fact_chunk` (versioned, chunk là dataset phái sinh chung) từ draft 6 bảng
**vẫn giữ nguyên thiết kế**, đánh dấu **deferred** vì AI chưa collect được
review và PDF hướng dẫn. Khi có data: (a) DE bổ sung 2 bảng này vào Gold
(khuyến nghị — giữ chunk chung, embedding vẫn là sidecar AI), hoặc (b) AI
tự ingest sidecar riêng (RAG tách khỏi Gold, mất provenance chung).
Trong thời gian chờ: `get_documents` trả rỗng; advisor tư vấn dựa trên
`dim_product.description` + spec EAV + `fact_product_rating` (điểm tham
khảo), và **thừa/thiếu evidence được nói thẳng, không bịa** — hành vi này
code đã xử lý sẵn.

## Phụ lục — so chiếu với draft 6 bảng cũ (31/10)

| Draft cũ | Schema DE (9 bảng) | Trạng thái |
|---|---|---|
| dim_product (MAP attributes) | dim_product + dim_product_specification (EAV) | Thay bằng EAV — adapter phải parse (OPEN-1) |
| fact_offer (append) | fact_product_listing (SCAD-2) | Chốt SCAD-2 |
| offer_current (bảng riêng) | flag `is_current` + index trên fact_product_listing | Chốt |
| fact_document | Chưa có (deferred) | Đợi data review/PDF |
| fact_chunk | Chưa có (deferred) | Đợi data |
| dim_attribute_registry | Chưa có (mất `compare_direction`) | AI giữ mapping (OPEN-2) |
| — | dim_retailer, dim_category, dim_date | Thêm mới, dùng được |
| — | fact_product_rating | Thêm mới, dùng làm điểm tham khảo |
| — | fact_webui_event, fact_recommended | Giai đoạn sau / cần xác nhận (OPEN-5) |
