# RAG Document Contract — draft (AI + DE, 27/11/2026)

Trạng thái: **DRAFT - PENDING DE**. Không thay thế DATA_CONTRACT §6 (deferred documents);
mục đích là chốt đủ để chạy một **vertical slice** RAG trên serving-db Neon hiện tại,
không bắt DE thay đổi Gold pipeline. Mọi quyết định license/mapping phải do DE sign-off
trước khi ingest.

## 0. Mục tiêu và giới hạn

Mục tiêu: AI đọc tài liệu thật (manual/hướng dẫn, spec sheet, review mở có quyền sử dụng)
gắn theo `product_key`, retrieve theo intent, trả lời có provenance; review chỉ là
evidence, không trở thành attribute catalog (giữ nguyên nguyên tắc: không đưa
LLM-generated hay crawled fact vào Gold/catalog).

Ngoài phạm vi slice: toàn bộ 38 category, personalization/feedback loop, pgvector
production, tự động crawl. Slice đề xuất: **1–2 category có data nhiều nhất và
identity tốt nhất trong Neon (dự kiến laptop + computer_monitors), ~20–50 product**,
chọn theo kết quả profiling (mục 5).

## 1. Product identity — điều kiện tiên quyết

Tài liệu thật chỉ được gắn vào `product_key` (khóa chính `catalog_product`).
Không dùng tên tự do, không dùng LLM để đoán mapping. Ba tầng:

1. **Tầng 1 — source URL**: `catalog_product.product_url` (link listing trên
   nguồn). Nếu manual/spec/review nằm cùng source và có thể truy vết từ URL
   listing → mapping có căn cứ.
2. **Tầng 2 — deterministic code match**: brand (chuẩn hóa, không dấu,
   casefold) + model tokens từ `name`. Chỉ chấp nhận khi khớp *đúng một*
   `product_key` trong category; nhiều ứng viên hoặc không khớp → tầng 3.
3. **Tầng 3 — bảng mapping được DE rà**: `document_product_map` (bên dưới),
   trạng thái `matched` chỉ được set thủ công/DE review. Tài liệu chưa matched
   nằm trong *quarantine* (bảo quản nhưng không retrieve), không bao giờ
   auto-link theo suy diễn.

Lý do chặt như vậy: F8 (DATA_CONTRACT §7) — product group là
`EXACT_BRAND_MODEL_HEURISTIC`, provisional; cùng tên model có thể thuộc nhiều
nguồn khác nhau. Gắn nhầm tài liệu = bịa evidence, nặng hơn cả thiếu evidence.

## 2. Loại tài liệu và license

| Loại | Mã document_type | Nguồn điển hình | License |
|---|---|---|---|
| User manual / HDSD | `user_manual` | PDF hãng theo model (support page) | Thường cho phép lưu + trích dẫn; DE xác nhận per-source |
| Spec sheet | `spec_sheet` | PDF hãng | như manual |
| Review mở | `user_review` | nguồn DE cho phép (rộng: blog/forums có terms) | **Bắt buộc DE duyệt danh sách source** trước ingest |
| Bảo hành | `warranty` | hãng | như manual |

Quy tắc cứng:
- Không crawl ẩn ý (giữ nguyên nguyên tắc evidence pipeline: "explicit JSON/JSONL
  exports, never crawl implicitly" — ingest là export đã thu thập, có
  `fetched_at` + `content_hash`).
- Rating điểm/review_count tiếp tục loại khỏi nội dung tư vấn (quyết định A4),
  chỉ dùng text review thật.
- Mỗi source phải ghi: `source_url`, `source_name`, `license_note` (căn cứ
  quyền sử dụng), `fetched_at` (UTC). Thiếu `source_url` → không ingest dữ liệu
  thật (fail-closed, khớp validator hiện có: "Real documents require a source URL").

## 3. Schema (sidecar Neon — phương án slice; Gold dataset là phương án dài hạn)

Giữ đúng 2 dataset logic của DATA_CONTRACT §6 (`fact_document`, `fact_chunk`)
nhưng vật lý hóa trong Neon vì slice cần chạy ngay; khi DE muốn đưa vào Gold
publication thì job sync viết thêm 2 bảng này — schema không đổi.

```sql
-- role riêng ai_doc_write (chỉ INSERT/UPDATE/DELETE 2 bảng này + mapping),
-- KHÔNG dùng gold_sync, không chạm catalog_*.
CREATE TABLE IF NOT EXISTS fact_document (
    document_id      text PRIMARY KEY,        -- định danh ổn định, không đổi khi nội dung đổi
    product_key      text REFERENCES catalog_product(product_key),
    document_type    text NOT NULL,           -- user_manual|spec_sheet|user_review|warranty
    title            text,
    language         text NOT NULL DEFAULT 'vi',
    source_url       text NOT NULL,
    source_name      text,
    license_note     text NOT NULL,           -- căn cứ quyền sử dụng (DE sign-off)
    fetched_at       timestamptz NOT NULL,    -- UTC
    content_hash     text NOT NULL,          -- sha256 của text gốc
    status           text NOT NULL DEFAULT 'active' CHECK (status IN ('active','quarantined','superseded'))
);

CREATE TABLE IF NOT EXISTS fact_chunk (
    chunk_id         text PRIMARY KEY,        -- "<document_id>::chunk:<hash16>:<offset>"
    document_id      text NOT NULL REFERENCES fact_document(document_id),
    product_key      text NOT NULL,           -- denormalized để filter retrieval theo product
    text             text NOT NULL,
    char_start       integer NOT NULL,
    char_end         integer NOT NULL,
    content_hash     text NOT NULL
);

CREATE TABLE IF NOT EXISTS document_product_map (
    mapping_id       bigserial PRIMARY KEY,
    document_id      text NOT NULL REFERENCES fact_document(document_id),
    product_key      text NOT NULL REFERENCES catalog_product(product_key),
    match_tier       text NOT NULL CHECK (match_tier IN ('source_url','deterministic','de_reviewed')),
    status           text NOT NULL CHECK (status IN ('matched','conflict','unverified')),
    reviewed_by      text,
    reviewed_at      timestamptz
);
```

Chunking giữ nguyên tham số pipeline evidence hiện có (1200/150, overlap;
ID chunk thay đổi khi nội dung đổi) để `LocalEvidenceSearch` và
`validate_document` không phải sửa: `fact_chunk` xuất ra đúng shape
`document` (text, document_id, product_id, document_type, source_url,
observed_at=fetched_at, is_mock=false, content_hash, char offsets).

## 4. Adapter phía AI

- `GoldPgRepository.get_documents(product_ids)` đọc `fact_chunk` JOIN
  `fact_document WHERE status='active' AND product_key=ANY(...)`. Chưa có dữ
  liệu → trả `[]` (hành vi deferred hiện tại không đổi, test vẫn xanh).
- `inspect_products`/discovery evidence pipeline không đổi: evidence phải thuộc
  đúng product + đúng lượt (validator hiện có).
- Thêm flag CLI/API `--evidence-source neon|file|none` (default `neon` khi
  repository là gold; file overlay giữ để demo fixture).

## 5. Profiling trước khi crawl (chạy local, read-only)

Script: `scripts/rag_profile_neon.py` (chỉ SELECT; an toàn với `ai_readonly`).
Trả về, theo category: số product, số có `product_url`, độ trùng (brand,name),
phân bố tên theo source, độ phủ offer hợp lệ. Kết quả quyết định:
(a) slice chọn category nào, (b) tỷ lệ ứng viên có thể bám tầng 1/2,
(c) có cần DE duyệt tầng 3 trước khi ingest hay không.

Lệnh:
```bash
export GOLD_PG_DSN="<ai_readonly>"   # DSN hiện có
PYTHONPATH=src .venv/bin/python scripts/rag_profile_neon.py
```

## 6. Thứ tự công việc (mỗi bước có gate riêng)

1. **DE duyệt spec này** (license per source, tầng mapping, role
   `ai_doc_write`) — không ingest trước khi có.
2. Chạy profiling (mục 5) → chốt slice (category + danh sách
   product_key) → AI báo DE số product trong slice.
3. DE/human thu thập tài liệu (manual/spec/review) theo danh sách source
   đã duyệt, xuất JSON/JSONL đúng shape §3 + mapping đề xuất (tier 1/2,
   status unverified).
4. AI ingest vào Neon bằng role viết document (kiểm: reconcile count,
   hash, orphan check — tương tự sync_run).
5. `get_documents` + Neon smoke test (bổ sung vào
   `tests/test_neon_readonly_smoke.py`: doc/chunk counts, ownership
   đúng product_key, fail-closed khi quarantined).
6. Benchmark evidence retrieval: lexical baseline (đã có) vs hybrid
   lexical+attribute; đo recall của intent chuẩn (pin, cân bằng, tiếng ồn,
   nâng RAM…) trên bộ question độc lập. **Chỉ sau khi benchmark cho thấy
   vector có lợi mới bàn pgvector** (giữ nguyên quyết định "không tự thêm
   infra").
7. DE review mẫu mapping tier 3 → promote `matched`.
8. Cập nhật DATA_CONTRACT §6 từ deferred → active (kèm ghi chú slice).

## 7. Tiêu chí hoàn thành slice

- `get_documents` trả tài liệu Neon thật, đúng product_key, không trộn fixture.
- 100% document có `source_url` + `license_note` + hash; quarantined không
  bao giờ vào retrieval.
- Review trái chiều giữ nguyên văn + provenance (không gộp thành "nội dung
  đã xác thực"); agent phải phân biệt được "review nói X" vs "catalog nói Y".
- Benchmark evidence: recall@5/groundedness có số so với baseline; câu trả
  lời final dẫn evidence ID thật.
- Full suite xanh, Neon smoke (catalog + document) pass trên `ai_readonly`.

## 8. Điều DE cần phản hồi

1. License: cho phép lưu + trích dẫn manual/spec của những hãng/source nào
   trong slice? Review từ source nào được phép (rộng hay hẹp)?
2. Tầng mapping: có chịu review `document_product_map` tier 3 (quy mô slice
   ~vài chục bản) không, hay chỉ nhận tier 1/2 và để tier 3 sau?
3. Vật lý hóa: chấp nhận sidecar Neon 3 bảng (§3) cho slice, hay bắt buộc
   chờ dataset Gold (mất thời gian demo)?
4. Role DB: cấp `ai_doc_write` (chỉ 3 bảng document) trong project
   `raspy-tree/serving-db`?
5. Cadence: tài liệu slice là một lần (static) hay cần refresh (fetched_at
   mới) — ảnh hưởng KPI vận hành.
