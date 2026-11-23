# Kiểm tra triển khai

Cập nhật **2026-11-20**: máy local Python 3.13 chạy `python -m unittest discover -s tests -v`:
**120 tests pass**, bao gồm 3 integration tests trên PostgreSQL local; không gọi Gemini.
Gold sync chạy trên JSON sample: 100 products, 100 offers, 1.685 attributes; parse report
1.598 ok, 3 ambiguous, 84 missing, 0 unparseable. `eligible`: 59 IN_STOCK, 41 OUT_OF_STOCK.

Các kiểm chứng này xác nhận code path/sample, không xác nhận chất lượng tư vấn tổng quát,
registry chưa được DE duyệt hay production readiness. Smoke tests Gemini fixtures bên dưới
là ghi nhận trước đây (2026-10-30), không chạy lại trong lần Gold integration. Phạm vi hiện
có fixtures, một agent LangGraph, PostgreSQL Gold read-model trên sample JSON.

## Kiểm tra tự động

```bash
PYTHONPATH=src .venv/bin/python -m unittest discover -s tests -v
```

143 tests pass (77 baseline 31/10 + 43 tests Gold: parser, sync, PG repository, 3 PG integration + 11 tests multi-category/COPY + 12 tests registry v2 draft: parser scoping theo category, rules mới first_hz/first_ms/first_nits/first_dpi/first_w/first_mbs/first_pages, weight grams, 5 allowlist danh mục mới fail-closed). 12 test cần langgraph (advisor/api/sessions/requirements) chạy trên máy local.. Cài extras api,test,gold; nếu chưa cài FastAPI, HTTP tests được skip; 3 test PG integration tự skip khi thiếu psycopg + GOLD_PG_DSN + GOLD_SAMPLE_PATH. Không gọi Gemini/network trong suite. Bao phủ:

- Lọc cứng, input sai, min/max mâu thuẫn, nguồn lỗi và nhãn fixtures.
- Evidence thuộc đúng ID, unknown IDs, giới hạn hit và thiếu bằng chứng.
- Routing LangGraph, sửa tool call/final response sai, giới hạn vòng/call/context.
- Patch yêu cầu qua nhiều lượt: giữ RAM khi giảm ngân sách, xoá điều kiện rõ ràng,
  equality aliases, update mâu thuẫn không làm hỏng state, phiên độc lập.
- Discovery không được nới/làm lệch state; update làm mất hiệu lực pool và evidence.
- Thẻ sản phẩm lấy giá/thuộc tính từ catalog; typo 13 kg so với 1,3 kg trong reason
  bị từ chối để model sửa.
- .env được đọc literal, không chạy shell hoặc ghi đè biến môi trường đã có.

## Smoke test Gemini thật

Đã gọi Gemini với cấu hình cục bộ (không lưu key hoặc response headers vào tài liệu):

1. Laptop dưới 20 triệu, RAM >= 16 GB, nhẹ để đi học: state revision 1, chọn
   `fixture-laptop-travel` và `fixture-laptop-code`.
2. Giảm ngân sách còn 18 triệu, giữ yêu cầu còn lại, tìm evidence pin: revision 2,
   giữ min_ram_gb=16, chọn `fixture-laptop-code`.

Cả hai lượt trả recommended. Kiểm tra bằng code ngân sách và RAM trong state,
đồng thời giá các product cards không vượt ngân sách mới. Đây là smoke test,
không chứng minh chất lượng tư vấn tổng quát hay dữ liệu sản phẩm thật.

## Những điều chưa được đảm bảo

- Model vẫn chịu trách nhiệm hiểu câu người dùng và tạo patch đúng ý; schema
  không chứng minh patch phản ánh chính xác lời người dùng.
- Validation trọng lượng chỉ bắt dạng số + kg trong reason, không kiểm tra tất
  cả facts/so sánh/con số trong answer hoặc limitations.
- Fixtures/review hư cấu; local lexical/attribute không phải vector retrieval.
  Provider Gemini opt-in đã có vector search, chưa benchmark dữ liệu thật.
- Chưa có quality benchmark đầy đủ hoặc personalized ranking. API FastAPI và
  SQLite persistence đã triển khai; xem phần API bên dưới. Chưa có frontend.

## Retrieval và nạp tài liệu (local)

Thêm 15 tests về query không dấu, battery/pin expansion, ưu tiên nhẹ qua weight,
hard filters trước ranking, không loại sản phẩm thiếu evidence, truy xuất tài liệu
phủ định, provider trả provenance sai, mock mismatch, evidence failure fallback,
chunk IDs/offsets, atomic ingest, orphan/duplicate documents và source URL.

Đã chạy CLI ingest catalog fixture thành 12 passages JSONL, sau đó inspect query
`battery` tìm đúng review pin của fixture-laptop-code, giữ parent document ID.
Không dùng Gemini hoặc embeddings API trong lần kiểm tra retrieval này.

## Gemini embeddings

Thêm 11 tests offline về batch request, task/dimension/headers, chuẩn hóa vector,
cache qua instance, đổi nội dung/model/task, reject vector hỏng, lỗi HTTP sanitized,
batch >100, prefilter trước embeddings/top-k, semantic channel và local fallback.

Đã chạy live provider gemini-embedding-001 với 4 đoạn fixture thuộc 2 laptop và
2 query: 2 API requests (documents batch + query batch). Inspection query lặp lại
và lần inspection thứ hai không tăng số API requests. Review pin của Code và
Travel được truy xuất; đoạn phủ định "chưa có kiểm thử" vẫn được giữ nguyên.
Không suy luận từ similarity thành bằng chứng tích cực.

## Gold PostgreSQL serving store (20/11/2026)

Đã chạy trên máy local (macOS, Python 3.13, PostgreSQL 16 Docker) với file
`docs/ai_recommendation_laptops_sample_20261120.json`; không gọi Gemini trong
integration tests. Cần cài optional extra `gold` với binary driver trong môi
trường dev: `.venv/bin/python -m pip install -e '.[gold]'` (nếu project extra
chỉ cài `psycopg` pure, dùng tạm `.venv/bin/python -m pip install
'psycopg[binary]>=3.1,<4'`). Database demo đã phải recreate một lần do schema
cũ không có `availability_status`; DDL hiện thêm `ALTER TABLE ... ADD COLUMN
IF NOT EXISTS`, nên sync hỗ trợ DB cũ cho cột này.

Lệnh đã chạy thành công:

```bash
export GOLD_PG_DSN='postgresql://khodo:<dev-password>@localhost:5433/gold_serving'
export GOLD_SAMPLE_PATH="$PWD/docs/ai_recommendation_laptops_sample_20261120.json"
PYTHONPATH=src .venv/bin/python -m shopping_workflow.gold.sync \
  "$GOLD_SAMPLE_PATH" --dsn "$GOLD_PG_DSN"
PYTHONPATH=src GOLD_PG_DSN="$GOLD_PG_DSN" GOLD_SAMPLE_PATH="$GOLD_SAMPLE_PATH" \
  .venv/bin/python -m unittest tests.test_gold_pg_integration -v
```

Kết quả live: sync run_id=2; 100 product, 100 offer, 1.685 attribute;
1.598 ok, 3 ambiguous, 84 missing, 0 unparseable; 59 IN_STOCK / 41
OUT_OF_STOCK. Integration: 3/3 pass — repository shape/eligibility, hard
constraints, inspection attributes/evidence deferred. Sau đó trên máy local
full suite: 120 tests pass trong 1.194s, nhưng phát hiện `ResourceWarning`
cho PG connection chưa đóng. Fix connection lifecycle đã thêm trong commit
`b8ef66c`; cần chạy lại full suite để xác nhận warning biến mất.

CLI Gold smoke: `python -m shopping_workflow.cli --repository gold
--gold-dsn "$GOLD_PG_DSN" --query ... --json` trả `metadata.source=gold_pg`,
`is_mock=false`, cards có giá/stock/attributes PG. CLI đã phát hiện và fix
import lỗi sau khi làm `gold/__init__.py` lazy để bỏ RuntimeWarning của
`python -m shopping_workflow.gold.sync`. **Chưa chạy lại CLI sau fix**.

### Giới hạn & cảnh báo chất lượng

Smoke answer của Gemini vẫn có thể nói nhầm “dữ liệu mẫu giả định” dù cards
lấy từ Gold PG; limitations cũng có thể tự sinh (vd RAM soldered, brightness)
không có trong catalog. Metadata/card được kiểm soát bởi code, nhưng free-text
answer/reason/limitations chưa được fact-check tổng quát. Coi đây là lỗi
claim grounding cần xử lý/evaluate trước demo người dùng; không diễn giải
CLI exit success hay 120 tests pass thành câu trả lời đã đáng tin.

Parser, sync và adapter chưa đồng nghĩa Gold integration production-ready:
registry còn draft chờ DE duyệt, export thiếu `gold_snapshot_id`, không có
staging/swap/rollback production, auth/observability chưa hoàn thiện.

Cảnh báo giới hạn áp dụng trên trạng thái mới: model vẫn chịu trách nhiệm hiểu lời người dùng và tạo patch đúng ý; schema không chứng minh patch phản ánh chính xác yêu cầu. Validation trọng lượng chỉ bắt một nhóm lỗi trong reason, không kiểm tra toàn bộ facts/so sánh/con số trong answer hoặc limitations. Fixtures hư cấu và Gold sample chưa sign-off; retrieval chưa benchmark trên catalog thật. Chưa có quality benchmark đầy đủ hoặc personalized ranking. API FastAPI và SQLite persistence đã triển khai; chưa có frontend.

End-to-end live: LangGraph → update_requirements → discover_products →
inspect_products → finish_response với Gemini chat + embeddings đã trả recommended,
chọn Travel/Code, đúng RAM >=16 và ngân sách <=20 triệu. Các evidence references
thuộc đúng sản phẩm. Lượt này thêm 1 embedding API request và 9 cache hits.
Các bài live là smoke tests trên fixtures, không phải benchmark tổng quát.

## API và session persistence

Thêm 21 tests: HTTP auth/token isolation, OpenAPI, body validation, idempotent retry,
stale version/busy conflicts, error sanitization, model failure vs state commit,
restart, delete/cascade, pagination, expired lease fencing, CORS explicit và hai
lượt qua HTTP + LangGraph với model giả lập giữ đúng RAM khi đổi ngân sách.
HTTP tests không gọi Gemini. Token chỉ được lưu hash; history không lộ raw context.

Smoke test server thật: Uvicorn trên localhost chạy được health, tạo phiên và đọc
phiên có bearer token. Server tự tắt sau kiểm tra; không gọi Gemini trong bài này.
