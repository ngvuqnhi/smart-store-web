# Gold layer contract — dữ liệu cho AI layer (draft, chưa chốt)

Trạng thái: **draft để trình bày với DE**, bản thảo 31/10/2026. Gold chạy trên
**Delta**. Đây là yêu cầu cấu trúc từ phía AI layer, không phải đặc tả vật lý đã
thỏa thuận; các mục `[OPEN]` là câu hỏi cần DE trả lời trước khi build.

Mục đích: Gold cung cấp đúng 3 mẫu truy vấn mà `CatalogRepository` (adapter AI)
cần. DE không cần hiểu retrieval của AI; AI không cần scan Gold thô. Mọi bảng có
provenance + thời gian; mock/real tách tuyệt đối.

## 1. Tổng quan 6 bảng

| # | Bảng | Chế độ Delta | Role |
|---|---|---|---|
| 1 | `dim_product` | current (merge upsert) | Entity ổn định: product/variant, thuộc tính, active flag |
| 2 | `fact_offer` | **append-only event** | Giá/kho per supplier per product, đổi nhanh, audit được |
| 3 | `offer_current` | current (build từ fact_offer) | Mỗi (product_id, supplier_id) giữ 1 offer mới nhất hợp lệ |
| 4 | `fact_document` | append-only | Tài liệu gốc (text sạch), không sửa sau khi vào Gold |
| 5 | `fact_chunk` | append-only, versioned | Đơn vị retrieval; re-chunk = chạy lại với version mới |
| 6 | `dim_attribute_registry` | reference (merge, thay đổi hiếm) | Thuộc tính/đơn vị/kiểu/dự hướng so sánh theo category |

Nhóm hiện tại: category `laptop`. Thiết kế phải cho phép thêm category mới
(router, ssd, monitor…) **không cần bảng mới** — chỉ thêm data và registry entry.

## 2. DDL sketch (Delta)

> Khung để DE tinh chỉnh theo style nội bộ (naming, partitioning, storage format).
> Mọi timestamp là UTC, dạng `TIMESTAMP`.

### 2.1 dim_product — current

```sql
CREATE TABLE gold.dim_product (
  product_id      STRING NOT NULL,   -- PK, stable
  variant_id      STRING,            -- null nếu không phân biến thể
  category        STRING NOT NULL,   -- 'laptop'
  name            STRING NOT NULL,
  brand           STRING NOT NULL,
  is_active       BOOLEAN NOT NULL,
  attributes      MAP<STRING, DOUBLE>,   -- ram_gb, storage_gb, weight_kg, ...
  schema_version  STRING NOT NULL,       -- ví dụ '1.0'
  updated_at      TIMESTAMP NOT NULL
)
CLUSTER BY category, product_id;
```

- **Merge rule:** upsert theo `product_id`; `is_active` chỉ DE được phép đặt
  false (retire), không xóa row. `attributes` chỉ chứa key đã đăng ký trong
  registry (validate khi load). `[OPEN] SCD: snapshot theo ngày hay
  last-update-only đủ?`
- Chênh lệch so với fixture hiện tại: fixture gộp `offers` trong product; Gold
  tách offers thành bảng riêng — adapter AI sẽ đọc bảng `offer_current`, không
  đọc offers lồng.

### 2.2 fact_offer — append-only event

```sql
CREATE TABLE gold.fact_offer (
  event_id        STRING NOT NULL,   -- DE sinh, idempotent load
  offer_id        STRING NOT NULL,
  supplier_id     STRING NOT NULL,
  product_id      STRING NOT NULL,   -- FK dim_product
  variant_id      STRING,
  price_vnd       BIGINT,            -- nguyên dương; currency khác thì null
  currency        STRING,
  stock_quantity  INT,
  availability_status STRING,        -- enum: IN_STOCK, OUT_OF_STOCK, ...
  source          STRING NOT NULL,   -- tên nguồn/pipeline
  observed_at     TIMESTAMP NOT NULL -- thời điểm nguồn đo, không phải load time
)
PARTITION BY date(observed_at);
```

- Chỉ append; supplier đổi giá = event mới, không sửa event cũ.
- `event_id` cho phép load idempotent khi pipeline chạy lại.

### 2.3 offer_current — current, build từ fact_offer

```sql
CREATE TABLE gold.offer_current (
  offer_id        STRING NOT NULL,
  supplier_id     STRING NOT NULL,
  product_id      STRING NOT NULL,
  price_vnd       BIGINT NOT NULL,
  currency        STRING NOT NULL,
  stock_quantity  INT NOT NULL,
  availability_status STRING NOT NULL,
  observed_at     TIMESTAMP NOT NULL,
  valid_from      TIMESTAMP NOT NULL  -- event cũ hơn bị thay khi nào
)
CLUSTER BY product_id;
```

- Build bằng merge job: giữ record mới nhất theo `(product_id, supplier_id,
  observed_at, event_id)`. `valid_from` = `observed_at` của event đã thắng.
- **AI adapter chỉ đọc bảng này** (mẫu 1+2 bên dưới), không tự tính
  "latest per supplier" từ history.
- `[OPEN] Offer bị thay (giá mới) có giữ lại bản cũ trong offer_current
  không, hay chỉ giữ hiện tại? Đề xuất: chỉ hiện tại; history nằm trong
  fact_offer. AI cần "giá tại thời điểm tư vấn" thì query fact_offer bằng
  time-travel Delta (AS OF) — DE xác nhận pattern này được dùng không?`

### 2.4 fact_document — append-only

```sql
CREATE TABLE gold.fact_document (
  document_id     STRING NOT NULL,   -- PK, DE sinh stable
  product_id      STRING NOT NULL,
  variant_id      STRING,
  document_type   STRING NOT NULL,   -- enum: manufacturer_spec, user_review, ...
  text            STRING NOT NULL,   -- text sạch, không giữ HTML/PDF thô
  source_url      STRING,            -- http(s) nếu nguồn online
  publisher       STRING,
  language        STRING,            -- default 'vi'
  observed_at     TIMESTAMP NOT NULL,
  is_mock         BOOLEAN NOT NULL
)
PARTITION BY date(observed_at);
```

- Không sửa row; bản cập nhật nội dung = document mới (mỗi nguồn/phiên bản là
  1 record). Đây là tầng "nguyên bản" để audit và re-chunk.
- Rule mock/real: `is_mock=true` thì không được có `source_url` thật và phải
  sống trong store mock riêng; không trộn vào Gold real.

### 2.5 fact_chunk — append-only, versioned

```sql
CREATE TABLE gold.fact_chunk (
  chunk_id        STRING NOT NULL,   -- stable khi nội dung không đổi
  document_id     STRING NOT NULL,   -- FK fact_document
  product_id      STRING NOT NULL,
  text            STRING NOT NULL,
  offsets         STRING NOT NULL,   -- (start, end) trong text gốc
  content_hash    STRING NOT NULL,   -- hash(text) chuẩn hóa
  chunking_version STRING NOT NULL,  -- ví dụ 'chars-1200-150-v1'
  observed_at     TIMESTAMP NOT NULL,
  is_mock         BOOLEAN NOT NULL
)
PARTITION BY chunking_version;
```

- Chunk là **dataset phái sinh ổn định, chung cho nhiều consumer** nên nằm Gold,
  không để mỗi service tự chunk (tránh embedding/index lệch nhau).
- Re-chunk (đổi độ dài/overlap) = pipeline chạy lại với `chunking_version`
  mới; partition cũ giữ lại hoặc drop theo policy retention `[OPEN]`.
- `chunk_id` = hash(document_id + content_hash + chunking_version) để load
  idempotent.
- Boundary: **embedding vector không nằm ở đây.** Vector là sidecar của AI
  service, key theo `(content_hash, model, dimensions, task)`. Đổi model
  embedding → rebuild sidecar, không đụng Gold.

### 2.6 dim_attribute_registry — reference

```sql
CREATE TABLE gold.dim_attribute_registry (
  category        STRING NOT NULL,
  attribute_key   STRING NOT NULL,   -- 'ram_gb', 'weight_kg', 'price_vnd', ...
  data_type       STRING NOT NULL,   -- int, double, enum, string
  unit            STRING,            -- gb, kg, vnd, ...
  compare_direction STRING,          -- 'higher_better' | 'lower_better' | 'none'
  valid_min DOUBLE, valid_max DOUBLE,
  valid_values    ARRAY<STRING>,     -- nếu enum (availability_status, material...)
  active          BOOLEAN NOT NULL,
  updated_at      TIMESTAMP NOT NULL
)
CLUSTER BY category;
```

- Đây là bảng khiến "thêm category mới mà không sửa code retrieval" thật sự
  chạy được: discovery/registry-based filters đọc bảng này, model không tạo
  cột tùy ý.
- `compare_direction` phục vụ kênh attribute preference (ví dụ weight_kg =
  lower_better), thay vì hardcode trong code như hiện tại.
- `[OPEN] Ai giữ ownership: DE (vì là metadata dữ liệu) hay AI service (vì
  phục vụ retrieval)? Đề xuất DE giữ, AI review các entry mới. `

## 3. Quy tắc chung DE cần cam kết

1. **Provenance mọi dòng:** `source`/`observed_at` ở offer, `source_url`/
   `observed_at` ở document/chunk. Không được có row "không rõ nguồn".
2. **ID mapping:** `product_id` là key duy nhất nối dim_product ↔
   fact_offer ↔ fact_document ↔ fact_chunk. Mapping với ID nguồn nằm trong
   pipeline Gold, không phải trong adapter AI.
3. **Freshness SLA `[OPEN]`:**
   - `offer_current` — đề xuất ≤ 1 ngày (dữ liệu giá/kho), có thể tighter nếu
     DE cho phép. Cần con số cam kết.
   - `fact_document` / `fact_chunk` — đề xuất weekly; review mới không có
     SLA cứng, pipeline chạy định kỳ.
   - `dim_product` — daily đủ.
4. **Delivery:** 3 bảng current/append đọc bằng Delta query (Spark/Pyspark,
   Databricks SQL, DuckDB đọc Delta, hoặc connector nào DE chọn) `[OPEN]` —
   AI adapter sẽ viết trên đúng engine DE xác nhận; không build Gold thành
   "chỉ đọc được bằng Spark".
5. **Time travel:** giữ log Delta đủ dài để query `fact_offer AS OF <ts>`
   trong vòng ≥ 7 ngày (evidence "giá tại thời điểm tư vấn") `[OPEN]`.
6. **Mock/real:** store mock (fixture hiện tại) tách hoàn toàn; Gold real
   không chứa `is_mock=true`.

## 4. Mapping vào `CatalogRepository` (adapter AI)

| Method adapter | Truy vấn Gold |
|---|---|
| `list_products(category)` | `dim_product WHERE is_active` JOIN `offer_current` (đủ điều kiện offer hợp lệ: IN_STOCK, stock>0, price>0) — pool nhỏ theo category |
| `get_products(product_ids)` | point lookup `dim_product` + `offer_current` theo IDs |
| `get_documents(product_ids)` | `fact_chunk` (hoặc `fact_document` cho inspector cần text nguyên vẹn) theo IDs |

"Offer hợp lệ" (IN_STOCK + stock > 0 + giá nguyên dương) hiện đang nằm trong
code tool; khi có Gold, rule này do DE enforce ở pipeline, adapter vẫn giữ
validation phòng thủ. `[OPEN] DE cam kết offer_current chỉ chứa offer hợp lệ,
hay adapter vẫn tự lọc?`

3 pattern đọc trên (mẫu 1–2 bên dưới) phải đạt latency cho 1 lượt chat:
pool nhỏ (vài chục–vài trăm dòng), nên đọc point/small-filter dưới ~1s.

## 5. Cách kiểm chứng trước khi build

1. **Contract test (offline):** DDL + JSON Schema từng bảng + 1 bộ sample
   mini (50–200 product laptop thật, offer 2 ngày, 1–2 document/máy,
   chunks + registry) phải load vào Delta test table thành công và pass
   validation (registry check, id mapping, provenance không null).
2. **Adapter test:** adapter AI đọc Gold-sample qua 3 method
   `CatalogRepository`; chạy lại bộ 77 tests hiện có của
   `shopping_workflow` **không sửa tools** — chỉ thay repository fixture bằng
   adapter.
3. **Provenance test:** drop 1 chunk / 1 document trong sample → inspect
   phải báo `missing_evidence`, không bịa; offer hết hạn (out-of-stock)
   biến mất khỏi `offer_current` đúng sau cycle.

## 6. Câu hỏi cần DE trả lời trước khi build Gold

- `[OPEN-1]` SCD dim_product: snapshot daily hay last-update-only?
- `[OPEN-2]` offer_current giữ bao nhiêu record per (product, supplier)?
  (Đề xuất: 1, hiện tại; history trong fact_offer + time-travel)
- `[OPEN-3]` Freshness SLA cụ thể của từng bảng (đề xuất ở mục 3)?
- `[OPEN-4]` Engine đọc Gold cho adapter: Spark/Databricks, Delta Lake on
  AWS, DuckDB, hay khác?
- `[OPEN-5]` Retention: fact_chunk các version cũ giữ bao lâu?
- `[OPEN-6]` Ownership của dim_attribute_registry (DE giữ, AI review)?
- `[OPEN-7]` offer_current có cam kết "chỉ offer hợp lệ" không?
- `[OPEN-8]` Quy tắc license/quyền sử dụng text review (document) — cần
  xác nhận DE có quyền đưa text review người dùng vào Gold cho AI đọc.

## 7. Ranh giới không nằm trong Gold (thuộc AI service)

- Embedding vectors (sidecar, key theo model/task/hash) và index FTS/ANN.
- Session state, lịch sử hội thoại, cache embedding.
- Chunking logic *thực thi* (Gold lưu kết quả chunk; công thức chunking
  là pipeline DE chạy theo version do 2 bên thỏa thuận).
