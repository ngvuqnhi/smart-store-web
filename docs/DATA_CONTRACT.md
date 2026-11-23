# Gold layer contract — dữ liệu cho AI layer

Trạng thái: **draft, cập nhật 20/11/2026 theo câu trả lời của DE
(run09 report, GOLD_SCHEMA_DESIGN_20261102, gold_transform/gold_spark)**.
Bản 11/11 (draft 9 bảng Delta → align data dictionary DE) đã được thay thế
một phần: nhiều `[OPEN]` có câu trả lời, và hai giả định cơ bản đã thay đổi.
Sau khi nhận bộ mẫu 100 laptop (`ai_recommendation_laptops_sample_20261120.json`),
OPEN-8 (dedup spec) đóng theo rule fail-closed; OPEN-3 không đặt TTL,
timestamp Gold là UTC; OPEN-4: catalog hiện là Hadoop/Spark trên Ozone S3G
(KHÔNG có REST catalog); draft registry spec_name→attribute trong
docs/SPEC_REGISTRY_DRAFT.md chờ DE duyệt; thêm mục 7 ghi phát hiện dữ
liệu ảnh hưởng trực tiếp adapter.

**Điểm thay đổi quan trọng nhất (20/11):**

- **Gold v1 KHÔNG phải 9 bảng vật lý.** Gold là **một bảng Iceberg
  `publication_v1` trên Ozone** chứa các dataset logic qua cột
  `dataset_name` + `payload_json` (report run09:
  `COMMITTED_AND_RECONCILED_SINGLE_TABLE`, bảng
  `gold_v1_local.gold_v1_prod_20261118_r2.publication_v1`).
- **Quy mô hiện có trong Gold:** 26.299 sản phẩm; 97.821 dòng listing
  (5.675 sản phẩm `is_current`); 307.868 dòng thông số; 97.821 rating.
- Dữ liệu Gold là **ảnh chụp theo Silver snapshot**, không phải truy vấn
  tồn kho trực tiếp; `is_current` được lấy từ observation Silver. Lịch
  publish Gold **chưa được xác nhận cố định** (không có căn cứ "3 ngày
  một lần" trong repo).
- Product groups còn **PROVISIONAL**; recommendation chưa được xác nhận
  sẵn sàng.
- **AI chưa có endpoint/catalog/credentials read-only** để đọc Gold
  (blocker duy nhất của adapter) — xem `[OPEN-4]` mục 3.
- `fact_recommended` **không phải đầu vào của AI**: là log các sản phẩm
  đã được đưa ra trong câu trả lời recommendation (xem mục 1).

## 1. Các dataset logic trong Gold v1 (bảng `publication_v1`)

| # | Dataset logic | Chế độ | Role | AI dùng? |
|---|---|---|---|---|
| 1 | `dim_product` | current | 1 dòng = 1 sản phẩm (bản hiện tại) | ✅ đọc |
| 2 | `dim_retailer` | reference | Chiều nhà bán lẻ | ✅ đọc |
| 3 | `dim_category` | reference (cây, `path`/`level`) | Phân loại phân cấp | ✅ đọc (filter category) |
| 4 | `dim_date` | reference | Chiều thời gian | join theo `date_key`, không filter chính |
| 5 | `dim_product_specification` | EAV: `normalized_value`, `raw_value`, `spec_unit`, `value_type` | Thông số kỹ thuật (giá trị là chuỗi) | ✅ đọc (parse có kiểm tra) |
| 6 | `fact_product_listing` | SCAD-2 (`valid_from`/`valid_to`/`is_current`), kèm `observed_at` | Giá/kho per (product, retailer) | ✅ đọc `WHERE is_current` |
| 7 | `fact_product_rating` | append theo ngày | Điểm rating + review_count, chuẩn hóa 0–5; **không có text review** | ✅ đọc (tham khảo) |
| 8 | `fact_webui_event` | transactional | Hành vi người dùng web | ❌ giai đoạn sau (feedback/CF) |
| 9 | `fact_recommended` | append | Log sản phẩm đã được đưa trong các câu trả lời recommendation; 1 dòng = 1 sản phẩm / 1 câu trả lời, nối qua `reco_session_id` | ❌ **không phải input của AI**; chưa được tạo trong Gold v1; output recommendation/embedding/WebUI ngoài phạm vi |

Ghi chú về `fact_recommended`: đây là **đường ghi/phân tích** của tầng
khuyến nghị (phân tích lượt đề xuất), không phải bảng để AI truy vấn. Nếu
sau này advisor AI là "engine tạo đề xuất", đường log output của AI là
việc của pha feedback loop — **giữ nguyên quyết định "AI không ghi Gold"**
ở giai đoạn hiện tại.

## 2. Mẫu truy vấn của AI (Gold source model; serving implementation xem §4b)

**Phân biệt:** phần này mô tả logical Gold/source model (`publication_v1`), không phải truy vấn chạy trực tiếp từ Advisor. Theo quyết định §4b, Advisor đọc PostgreSQL serving read-model; JSON sample là nguồn sync hiện tại. Gold full export/trigger → PG chưa được nối.

Mọi truy vấn là: `WHERE dataset_name = '<dataset>'` (+ các điều kiện trên
payload), parse `payload_json` phía AI.

| Method adapter | Truy vấn Gold |
|---|---|
| `list_products(category)` | `dataset_name='dim_product'` (join logic với `dim_category` theo path/category lá, `is_active = TRUE`) + `fact_product_listing` (`is_current = TRUE`, offer hợp lệ: giá > 0, đủ kho, condition phù hợp) + `dim_product_specification` (parse `normalized_value`/`spec_unit`/`value_type`) → pool nhỏ theo category |
| `get_products(product_ids)` | Point lookup theo các `product_key` trên 3 dataset nói trên |
| `get_documents(product_ids)` | **Deferred** — trả về danh sách rỗng đúng format (mục 6) |

Nguyên tắc giữ từ draft: truy vấn của advisor là **point/small-filter**
(vài chục–vài nghìn dòng theo category), không phải aggregate trên
lakehouse; ranking (RRF + attribute + soft intent) chạy trong code AI trên
pool đã đọc. Ở quy mô Gold hiện có (≤ ~300k dòng spec, 97k listing), đọc
một lượt discovery = 1 scan + parse JSON phía AI: hoàn toàn khả thi về CPU;
rủi ro thực là I/O Ozone/S3 và fetch metadata Iceberg. Chỉ tiêu: mẫu
1+2 trả về **< 1s** (gồm parse payload).

Lưu ý khác với 9 bảng vật lý: **không pushdown được thuộc tính vào predicate
SQL trên Iceberg** (thuộc tính nằm trong JSON); filter chạy phía AI. Nếu sau
này DE phát hành view Trino/SQL theo dataset thì adapter chỉ đổi lớp đọc.

## 3. Trạng thái các câu hỏi OPEN (cập nhật 20/11/2026)

1. **EAV convention — TRẢ LỜI (20/11), registry v20112026 ĐÃ PHÊ DUYỆT (20/11):**
   Bản phê duyệt: `docs/DE_REGISTRY_APPROVAL_20261120.md` (A1 mapping, A3
   eligibility, A4 bỏ rating, A5 UTC, C1 identity, C2 sign-off mẫu scope demo).
   **Vẫn chưa tick: A2 (quản trị sentinel theo source/spec) và A6 (quy tắc
   nhiều dòng cùng spec)** — parser/sync giữ nguyên hành vi fail-closed, chỉ
   hiệu lực chính thức chờ DE xác nhận 2 mục này. Các trường ops §1 của form
   (cadence, đường dẫn export, retention, người duyệt/ngày) vẫn để trống.
   TB → **×1024 (binary, DE xác nhận)** — parser cập nhật 22/11/2026.
   `spec_unit` null 100%, `value_type` không đáng tin (dòng `number` chứa
   cả "True"/"False" — 255/5833 dòng mẫu), `confidence_score` null.
   **`attribute_key` null 100% (5833/5833) trong Gold mẫu** — không có
   canonical mapping trong Gold; Silver có cấu hình chuẩn hóa theo nguồn
   nhưng không xuất ra Gold.
   → AI xây **registry `(source, spec_name) → attribute` theo danh sách tên
   quan sát được trong mẫu** (draft: `docs/SPEC_REGISTRY_DRAFT.md`),
   **DE phải duyệt registry trước khi bật numeric filter**. Quy tắc
   fail-closed đã chốt: đúng một giá trị rõ ràng + parse được + đơn vị
   rõ → dùng; nhiều giá trị khác nhau → *mơ hồ*, bỏ filter; sentinel
   (quan sát: `Đang cập nhật`, `Hãng không công bố`, `-`, `no_selection`,
   `SMS` chỉ trong `smember_sms`) → *không xác định*; **không dùng
   `value_type` một mình để quyết định số/không số**.
2. **`compare_direction` — VẪN MỞ:** schema không có hướng so sánh
   (trọng lượng thấp tốt hơn, RAM cao tốt hơn). AI giữ mapping phía code
   theo category (laptop trước); nếu DE muốn có thể thêm dataset
   `dim_attribute_registry` (thiết kế draft cũ vẫn dùng được).
3. **Freshness của `is_current` — KHÔNG ĐẶT TTL (DE xác nhận 20/11):**
   DAG Gold `schedule=None`, paused upon creation, **trigger thủ công**;
   crawler có lịch 3 ngày nhưng KHÔNG có nghĩa Gold publish 3 ngày/lần.
   Hệ quả: (a) **không đặt TTL cache**, (b) không nói "giá cập nhật
   ngày X". Cách nói chuẩn: "Giá được quan sát lúc `observed_at` trong
   Gold snapshot đã đọc" — adapter lưu `gold_snapshot_id` + `observed_at`
   vào metadata mỗi lượt.
   **Timezone (DE xác nhận):** timestamp trong Gold là **UTC** (Silver
   chuẩn hóa UTC rồi bỏ hậu tố; Spark session timezone UTC). Dữ liệu
   lưu/ghi metadata theo UTC; chỉ *hiển thị cho user Việt Nam* mới đổi
   sang Asia/Ho_Chi_Minh (UTC+7). Không cộng 7 giờ vào dữ liệu.
4. **Cách AI đọc Gold — DE xác nhận 20/11: catalog hiện là Hadoop/
   SparkCatalog trên S3G, KHÔNG có REST catalog:** Gold dùng Spark
   `SparkCatalog` loại hadoop, warehouse `s3a://lakehouse-gold`, Ozone
   S3G + `S3FileIO`. Endpoint Ozone S3G (runbook: `http://192.168.194.138:9878`)
   là endpoint S3, **không đồng nghĩa có REST catalog tương thích
   PyIceberg**. Muốn PyIceberg qua REST phải xác nhận/triển khai REST
   catalog. → Việc cần ops xác nhận: cơ chế đọc phù hợp catalog thực tế,
   network access, credentials read-only (không đưa credentials vào
   repo/file mẫu/chat).
   Hai đường (làm song song được):
   (a) **Đường live:** ops trả lời cơ chế đọc (S3G + file-based metadata,
   hay REST catalog sau khi triển khai) + credentials read-only;
   (b) **Đường mẫu (SẴN):** `ai_recommendation_laptops_sample_20261120.json`
   (100 laptop, xem mục 7) — dùng để phát triển + test adapter ngay;
   demo công khai chỉ sau khi DE lọc group PROVISIONAL + sign-off rà
   dữ liệu nhạy cảm (C1/C2). **Không dùng CSV export từ Silver preview
   làm bộ mẫu Gold.**
5. **`fact_recommended` — ĐÃ TRẢ LỜI, ĐÓNG:** log đầu ra của khuyến nghị
   (xem mục 1); chưa tạo trong v1; AI không đọc; không nằm trong adapter.
6. **Snapshot retention ≥ 7 ngày — DE xác nhận: KHÔNG có chính sách
   retention/expire cho Gold Iceberg** (job retention hiện có chỉ cho
   file local/transfer). **Không hứa tra lại snapshot sau này.** Audit
   (làm được ngay): mỗi câu trả lời lưu `gold_snapshot_id` +
   `observed_at` + sản phẩm đã trả về; muốn đảm bảo đọc lại được thì ops
   phải xác nhận retention + expiration policy.
7. **License text review — CHƯA XÁC NHẬN:** Gold hiện chỉ có điểm rating
   + review_count; chưa có text review và chưa thấy quy tắc license trong
   repo. Trước khi ingest text review: xác nhận nguồn, mục đích sử dụng,
   quy tắc lưu/trích dẫn. Giữ deferred (mục 6).
   **Rating (DE xác nhận 20/11, A4): không đưa điểm rating VÀ số review
   vào nội dung tư vấn** — `rating_scale_status=UNVERIFIED` 100%,
   `normalized_rating=null` 100%, ngữ nghĩa `review_count` chưa xác
   minh trong Gold design. Chỉ dùng lại khi DE xác nhận cách diễn giải.
8. **Rule dedup spec rows — ĐÓNG theo quyết định adapter (20/11):** DE xác
   nhận khóa dòng spec *có tính cả giá trị* nên không đảm bảo mỗi (product,
   spec_name) một dòng, và spec không có `observed_at` để chọn dòng mới
   nhất. **Gold có quy tắc chọn *observation*:** lấy observation
   `is_current` của listing; nếu không có thì observation mới nhất theo
   `crawl_batch_key` rồi `observation_id`; thông số được lấy từ
   observation sản phẩm đã chọn. Nhưng **không có rule dedup nghiệp vụ**
   (không có ưu tiên source hay giải quyết xung đột giá trị).
   → Rule adapter (fail-closed, giữ nguyên): chỉ dùng một thông số khi
   (i) đúng một giá trị rõ ràng cho (product_key, spec_name), (ii) parse
   được, (iii) đơn vị xác định được. Nhiều giá trị khác nhau → đánh dấu
   *mơ hồ*, bỏ filter đó (agent nói rõ "thông số chưa xác định"), không
   bịa. Repo DE chưa có mốc thay thế rule tạm này.

## 4. Cách kiểm chứng trước khi build adapter (cập nhật 20/11)

1. **Xóa blocker kết nối:** có (a) endpoint + read-only credentials, hoặc
   (b) bộ mẫu laptop 50–200 dòng đã lọc từ publication (kèm snapshot ID
   và thời điểm crawl) → viết adapter trên bộ mẫu trước.
2. **EAV check:** dump 50 dòng `dim_product_specification` thật, chạy qua
   rule parse (kiểm tra `value_type`/`spec_unit`) → filter `min_ram_gb >= 16`
   đúng; các dòng không parse được bị đánh dấu không xác định theo quy
   tắc mục 3.1.
3. **Latency:** đo `list_products('laptop') + is_current` trên bộ mẫu /
   Gold thật, mục tiêu < 1s (gồm parse payload_json). Nếu vượt: cache
   ngắn hạn pool phía AI (TTL = tần suất publish, sau khi xác nhận
   mục 3.3).
4. **Contract test:** adapter Gold thay repository fixture → bộ
   **120 test offline (77 baseline + 43 Gold, máy local Python 3.13) giữ
   xanh không sửa tools** (3 PG integration tự skip khi chưa có DSN).
   Test `get_documents` ở chế độ deferred (trả rỗng), đánh dấu
   rõ.
5. **Không trộn** bộ mẫu Gold (thật) với fixture catalog; kiểm
   provenance + thời điểm crawl trước khi đưa vào pipeline.

## 4b. Quyết định kiến trúc (20/11, user chốt): serving layer PostgreSQL

Người dùng chọn **xây PostgreSQL làm DB trung gian (serving store) ngay từ
demo**, theo hướng "production architecture early": Gold giữ vai trò
tổng hợp (source of truth duy nhất); AI **không đọc Gold/Ozone/Iceberg
trực tiếp ở production**; vector store (pgvector) nằm sẵn trong cùng DB
khi cần (mục 6).

**Ingestion/sync job (Gold → PG):**
- Nguồn sync hiện tại = JSON export đúng format bộ mẫu
  (`ai_recommendation_laptops_sample_20261120.json`). Hai phương án cho
  Gold full, DE chọn: (a) *khuyến nghị* — mỗi lần Gold publish, pipeline
  export JSON full đúng format mẫu → sync đọc JSON (sync không chạm
  Ozone/Iceberg, không cần credentials, reconcile theo số dòng/hash như
  Gold đang làm); (b) sync đọc trực tiếp Gold Iceberg qua S3G (catalog
  Hadoop = file-based metadata, không bắt buộc REST) — cần DE/ops xác
  nhận network + read-only creds.
- **Parser EAV chạy TRONG sync job** (không phải lúc query): module
  parse dùng chung, viết 1 lần có test đơn vị, đồng thời phục vụ demo
  (JSON sample) và production (sync). Registry theo
  `docs/SPEC_REGISTRY_DRAFT.md`; **DE chưa duyệt registry không chặn
  phát triển** (stamp `registry_version`), chỉ chặn demo công khai.
- Trigger theo sự kiện `gold_snapshot_id` mới (Gold trigger thủ công,
  không có cadence → không cron riêng, không TTL). Mỗi dòng PG mang
  `gold_snapshot_id` + `observed_at` (UTC) + `registry_version`.
- Reconcile như Gold: sau mỗi sync, đối soát số dòng/hash theo dataset +
  báo cáo tỷ lệ parse fail/ambiguous theo attribute (KPI vận hành;
  tỷ lệ cao → tín hiệu cần DE xem lại registry, không im lặng).
- **PG là read-model; không ai ghi ngược lên Gold.**

**Schema PG (4 bảng, tối giản — DDL trong `src/shopping_workflow/gold/pg_schema.sql`,
sync thêm `ALTER ... ADD COLUMN IF NOT EXISTS` cho DB tạo từ DDL cũ):**
- `catalog_product`: identity qua `product_key`/`listing_key` (KHÔNG
  dùng `dim_product_group` — F8/C1); is_active; provenance
  (`gold_snapshot_id`, `source_snapshot_id`, `observed_at` UTC,
  `registry_version`).
- `catalog_offer`: `price_vnd` bigint (đã parse từ string),
  `price_status`, `stock_quantity`, `stock_status`,
  **`availability_status` (IN_STOCK/OUT_OF_STOCK)** +
  **`eligible` boolean** (giá>0 và stock>0 — tính tại sync, phía tool
  vẫn tự lọc offer hợp lệ nên không đổi logic hiện có), `observed_at`.
- `catalog_attribute`: EAV typed (`attribute`, `value_num`, `value_str`,
  `value_status` ∈ {ok, missing, ambiguous, unparseable}, `raw_value`,
  `spec_name`, `source`, `registry_version`). Chọn EAV-typed thay bảng
  wide: mở category chỉ thêm row, không sửa DDL.
- `sync_run`: audit mỗi lần sync (run_id, snapshot, registry_version,
  row_counts, parse_report, finished_at) — reconcile theo mục 4b.

**Adapter AI (repo AI, không sửa tools):** class `GoldPgRepository`
implement protocol `CatalogRepository` (3 method), map PG → shape
fixture; chỉ expose attribute `value_status='ok'` (fail-closed);
`get_documents` deferred (list rỗng đúng format, mục 6); repository có
`close()` — CLI đóng khi thoát, API đóng sau mỗi turn. `psycopg` là
optional extra `[gold]` (binary wheel; chưa import ở đường fixture).
Bộ **120 test** (repo AI, `tests/`) giữ xanh với fixture làm mặc định;
3 test integration PG tự skip khi thiếu psycopg/DSN/sample.

**Trạng thái triển khai (20/11, đã commit + đang chạy được trên máy local):**
- Commit `d99377a` (gold layer) và `b8ef66c` (lifecycle connection +
  lazy imports). Working tree còn 3 sửa đổi chưa commit:
  (a) DDL thêm cột `availability_status` + migration `ADD COLUMN IF
  NOT EXISTS` (đã cần cho DB tạo từ schema cũ), (b) `write_to_pg`
  chuyển sang `conn.transaction()` + `RETURNING run_id` (khép audit
  vào cùng transaction; test offline mới `WriteToPgTest`), (c) test
  giữ connection mở sau `write_to_pg`. Nên commit nhóm này trước khi
  chạy thêm.
- Sync thật trên `ai_recommendation_laptops_sample_20261120.json`
  (PostgreSQL Docker local): `catalog_product`=100, `catalog_offer`=100,
  `catalog_attribute`=1685; parse_report: ok=1598, ambiguous=3
  (display_panel 1, gpu_model 2 — data MacBook dính HTML), missing=84,
  unparseable=0; 59 IN_STOCK / 41 OUT_OF_STOCK. CLI
  `--repository gold --gold-dsn ...` trả `metadata.source='gold_pg'`,
  `is_mock=false`, cards đúng giá/thuộc tính từ PG (smoke 20/11).
- **Provenance gap:** file mẫu **thiếu key `gold_snapshot_id`**
  (chỉ có `source_snapshot_id` = Silver) → `sync_run.gold_snapshot_id`
  null; DE cần thêm key này vào format export trước khi coi audit
  "giá tại thời điểm Gold" là đầy đủ.

**Giới hạn demo:** pool hiện hành theo mẫu 100 laptop = **59/100**
(13 giá ZERO + 41 stock=0 bị loại bảo thủ — F3; **DE đã APPROVE
điều kiện eligibility A3 trong form phê duyệt 20/11**). C2 sign-off
mẫu (scope demo) + C1 identity đã approve; registry v20112026 đã
duyệt; **còn mở: A2/A6 chưa tick và các trường ops §1** trước demo
công khai; cadence/retention chưa xác nhận → vẫn không đặt TTL và
không hứa tra snapshot cũ.

**Trạng thái và bước kế tiếp (cập nhật 22/11/2026):** (1) parser + PG schema + sync JSON sample + PG adapter đã triển khai; full suite 120 tests + CLI Gold pass trên máy local, không còn ResourceWarning (người dùng xác nhận 22/11; chạy lại sau khi thay TB→×1024). (2) Registry v20112026 + C1/C2 DE đã approve (form 22/11 trong docs) → **điều kiện demo gần đủ**; còn A2/A6 chưa tick + trường ops (cadence/export path/retention/người duyệt) chưa điền + `gold_snapshot_id` thiếu trong export. (3) bổ sung `gold_snapshot_id` vào export và nối Gold full export/trigger → PG, thêm staging/swap/rollback + benchmark trước production; (4) pgvector khi có document/chunk (mục 6) và benchmark retrieval cho thấy cần.

## 5. Ranh giới không nằm trong Gold (thuộc AI service)

- **PostgreSQL serving store + sync job + pgvector (khi cần)** — xem
  mục 4b; PG là read-model của Gold, không phải source thứ hai.
  Embedding vectors (sidecar, key theo `content_hash + model + task`);
  ANN: ưu tiên pgvector trong cùng DB serving khi có document, mới
  cân nhắc DB vector độc lập (Qdrant/LanceDB) khi vượt ngưỡng.
- Session state, lịch sử hội thoại, SQLite hiện có.
- `fact_webui_event`, `fact_recommended`: giai đoạn hiện tại **AI không
  ghi, không đọc** hai bảng này; khi làm personalization/feedback loop
  mới bàn đường ghi.

## 6. Deferred: document / chunk (RAG)

Thiết kế 2 dataset `fact_document` (text sạch, append-only, provenance) và
`fact_chunk` (versioned) **vẫn giữ nguyên**, đánh dấu **deferred** (chưa có
data review/PDF; text review còn phụ thuộc license — mục 3.7). Khi có data:
(a) DE bổ sung 2 dataset này vào Gold, hoặc (b) AI tự ingest sidecar riêng
(mất provenance chung). Trong thời gian chờ: `get_documents` trả rỗng;
advisor tư vấn dựa trên `dim_product.description` + spec EAV +
`fact_product_rating` (điểm tham khảo), **thừa/thiếu evidence được nói
thẳng, không bịa** — hành vi code đã xử lý sẵn.

## 7. Phát hiện từ bộ mẫu 100 laptop (20/11/2026) — ảnh hưởng trực tiếp adapter

Đo trên `ai_recommendation_laptops_sample_20261120.json` (100 sản phẩm, 100
listing current, 246 dòng listing SCAD-2, 5.833 dòng spec, 246 rating,
retailer: cellphones 50 + phucanh 50):

| # | Phát hiện | Hậu quả cho adapter |
|---|---|---|
| F1 | Mỗi "product" trong mẫu gắn đúng 1 listing/retailer; `dim_product` có sẵn `listing_id` | Không demo được "nhiều offer/sản phẩm" trên mẫu này; logic chọn offer rẻ nhất hợp lệ vẫn giữ (1 offer = 1) |
| F2 | `price` là chuỗi `"114990000.0000"`; 13/100 dòng current có `price_status=ZERO` (giá "0.0000") | Parse string→int (chỉ nhận dạng thuần số, không thì không hợp lệ); giá 0 → offer không hợp lệ (khớp quy tắc giá nguyên dương hiện có) |
| F3 | 41/100 dòng current có `stock_quantity=0` mà `stock_status=REPORTED` (DE A3: REPORTED chỉ nghĩa `stock_quantity` khác null, không xác nhận kiểm chứng kho; 0 chưa được xác nhận là "hết hàng") | **Giữ bảo thủ đến khi DE xác nhận:** loại giá=0/không có giá (13 dòng ZERO) và stock=0 (41 dòng) khỏi pool → pool demo = 59/100. Quyết định là của adapter, *chưa phải ngữ nghĩa DE xác nhận* |
| F4 | **Registry spec_name theo nguồn bắt buộc:** cùng khái niệm RAM, phucanh dùng `Dung lượng RAM`, cellphones dùng `laptop_ram` (50/50 theo nguồn) | Adapter phải có mapping spec_name→attribute *theo nguồn + category*; đây là phần profile của câu hỏi "mở rộng category" nhưng phát sinh ngay từ dữ liệu thật |
| F5 | Giá trị spec rất thô: `"1,7 Kg"` (dấu phẩy VN), `"Weight: 3.40 lb (1.54 kg)"`, `"Đang cập nhật"`, `"Hãng không công bố"`, `spec_unit` null gần như mọi dòng, `value_type=number` chứa cả `"True"` | Không tin `value_type`; parse per-spec-name với quy ước số VN/EN; thất bại → *không xác định* (rule OPEN-8) |
| F6 | Độ phủ parse (rule giá trị rõ ràng duy nhất): RAM 93/100, trọng lượng 85/100, màn hình 50/50, **pin Wh 26/50** | Intent "pin tốt" sẽ thiếu số liệu trên đa số máy → agent phải nói rõ, không suy ra từ battery text |
| F7 | Rating: `normalized_rating` null toàn bộ, `rating_scale_status=UNVERIFIED` toàn bộ, nhiều `rating_value="0.0000"`, `review_count` phần lớn 0 | **DE xác nhận (A4): bỏ cả điểm rating VÀ số review khỏi nội dung tư vấn** đến khi có cách diễn giải được xác nhận |
| F8 | 97 product group `identity_status=PROVISIONAL`, `EXACT_BRAND_MODEL_HEURISTIC`, chưa lọc | Không dùng product group để gộp/suy diễn; giữ 100 dòng riêng biệt; demo công khai cần DE lọc/rà (điều kiện mục 3.4b) |

Pool demo dự kiến theo F2+F3: **59/100 laptop hợp lệ** (giá>0, stock>0).

## Phụ lục — lịch sử các phiên bản contract

| Phiên bản | Trạng thái |
|---|---|
| Draft 31/10: 6 bảng Delta, 8 câu OPEN | Thay thế |
| Draft 11/11: align data dictionary DE 9 bảng (Iceberg/S3 catalog), 7 câu OPEN | Thay thế phần "9 bảng vật lý" |
| **20/11 (bản này):** bảng đơn `publication_v1` trên Ozone (dataset_name + payload_json); OPEN-5 đóng; OPEN-1/3/6/7 trả lời một phần; mới: dedup spec rows + blocker credentials | Hiện hành |
| 20/11 (bổ sung sau bộ mẫu): OPEN-8 ĐÓNG (fail-closed theo giá trị duy nhất); OPEN-3 không TTL, Gold timestamp là UTC; đường (b) mẫu JSON sẵn có kèm điều kiện chưa đáp hết; mục 7 phát hiện F1–F8 | Bổ sung |
| 20/11 (sau câu trả lời DE): OPEN-1/3/4/6/8 cập nhật theo DE (attribute_key null 100%, Hadoop catalog không REST, retention chưa có, observation rule); OPEN-7 bỏ rating; **draft registry spec_name→attribute (docs/SPEC_REGISTRY_DRAFT.md) chờ DE duyệt** | Bổ sung |
| 20/11 (chốt user): **serving layer PostgreSQL ngay từ demo** (mục 4b) — sync Gold→PG, parser trong sync, PG adapter, pgvector dự phòng; AI không đọc Ozone/Iceberg ở production | Hiện hành |
| 20/11 (triển khai Gold sample): schema vật lý 4 bảng (thêm `sync_run` so với mô tả 3 catalog table); `availability_status` + `eligible`; 120 tests tổng; sample sync + PG CLI/integration chạy local; `gold_snapshot_id` còn thiếu trong export | Đã smoke-test; registry/export chưa DE sign-off |
