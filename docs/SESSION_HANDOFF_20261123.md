# Session Handoff — ChatbotRecommendation_LakeHouse

Cập nhật: 23/11/2026

## 1. Mục tiêu đã chốt

Project xây **Agent Chatbot tư vấn sản phẩm phần cứng IT đa danh mục**. Chatbot dùng dữ liệu sản phẩm đã được DE tổng hợp/chuẩn hóa để:

- hiểu yêu cầu tự nhiên qua nhiều lượt chat;
- tìm và lọc sản phẩm theo category, giá, tồn kho và thông số;
- tư vấn giá/offer/nơi mua nếu dữ liệu có seller/source URL;
- giải đáp thông số;
- trả lời hướng dẫn sử dụng/manual khi document pipeline có dữ liệu;
- so sánh nhiều sản phẩm;
- giải thích rõ vì sao đề xuất sản phẩm, gồm điểm phù hợp, trade-off và dữ liệu chưa biết.

**Không làm ở giai đoạn này:** Solution Architect, bundle/compatibility solver, tư vấn cấu hình giải pháp nhiều sản phẩm, personalization/CF, multi-agent, production auth, Java/BFF đầy đủ.

Đa danh mục là yêu cầu chính; không thu hẹp hệ thống còn vài category chỉ để demo. Tuy nhiên mức độ tư vấn có thể khác nhau theo dữ liệu và metadata của từng category: category có mapping/attribute tốt thì specialized, category chưa có mapping thì generic (brand/giá/tồn kho/tên và thuộc tính có sẵn).

## 2. Kiến trúc tổng thể đã chốt

```text
Nguồn dữ liệu đa nguồn
  -> DE/Lakehouse: chuẩn hóa, registry, đơn vị, quality, provenance
  -> Gold export + snapshot
  -> Neon serving DB: catalog_product / catalog_offer / catalog_attribute / sync_run
  -> GoldPgRepository (read-only adapter)
  -> ProductTools
  -> LangGraph Shopping Advisor
  -> FastAPI / WebUI / CLI
```

Luồng AI:

```text
User query
  -> update_requirements (JSON có cấu trúc)
  -> canonical category + validate filter allowlist
  -> hard filter bằng code
  -> retrieval/ranking candidate pool
  -> inspect/evidence/offers khi cần
  -> rationale có cấu trúc
  -> LLM diễn đạt câu trả lời
```

LLM hiểu ngôn ngữ và điều phối; code chịu trách nhiệm hard constraints, dữ liệu, product IDs, offer eligibility, provenance và validation. Không xem RRF/retrieval score là xác suất phù hợp.

## 3. Trạng thái DE -> Neon hiện tại

DE đã sync full Gold vào Neon project `raspy-tree`, branch `develop`, database thực tế được xác nhận là `serving-db` (spec cũ từng ghi `gold_serving`, cần cập nhật tài liệu cho khớp).

Run hiện hành:

- `run_id = 6`
- `gold_snapshot_id = 5582750431266143111`
- `source_snapshot_id = 2406937415074480924`
- `registry_version = 20112026`
- `catalog_product = 26299`
- `catalog_offer = 5675`
- `catalog_attribute = 31576`
- parse: `ok=28862`, `missing=2687`, `ambiguous=27`, `unparseable=0`
- ambiguous: `gpu_model=17`, `display_panel=10`
- finished: `2026-11-23 10:12:19 UTC`

Row counts audit khớp row counts thực tế. Run 5 là sample 600 product; run 6 là full load và đã thay thế catalog bằng full rebuild. Các run 2–5 có cùng snapshot IDs nhưng scope khác nhau; nên bổ sung/export rõ `export_scope` hoặc `dataset_variant` nếu cần audit lâu dài.

AI phải đọc bằng role **`ai_readonly`**, không dùng role `gold_sync`. Không chạy `tests/test_gold_pg_integration.py` với DSN Neon dùng chung vì test gọi writer/full rebuild.

## 4. Giai đoạn đã triển khai trong phiên này

### Gate 1

Đã thêm `tests/test_neon_readonly_smoke.py`. Test chỉ đọc, không gọi sync writer/DDL/INSERT/UPDATE/DELETE/TRUNCATE. Nó kiểm tra identity, latest `sync_run`, row-count consistency, repository, `discover_products`, `inspect_products`.

Chưa chạy live Neon thành công trong sandbox vì sandbox thiếu `psycopg`/`langgraph`, Python local `.venv` 3.13 không khả dụng trong sandbox và package install bị chặn mạng. Không coi test skip là Gate 1 pass. Cần chạy trên máy local có `.venv` và DSN `ai_readonly`.

### Giai đoạn 2 multi-category

Đã thêm:

- `src/shopping_workflow/retrieval/category_capabilities.json`
- `src/shopping_workflow/retrieval/categories.py`
- `tests/test_categories.py`
- `tests/test_category_requirement_resolution.py`

Đã chỉnh:

- `src/shopping_workflow/agent/prompts.py`
- `src/shopping_workflow/schemas/requirements.py`
- `src/shopping_workflow/agent/graph.py`

Capability registry là metadata phía AI, không thay thế Gold registry của DE và không tự tạo taxonomy cha-con. Một số category specialized hiện có metadata: `laptop`, `computer_monitors`, `desktop_computers`, `gaming_devices`, `office_equipment`, `wifi`, `computer_components`. Category khác vẫn được giữ data-driven và fallback generic.

Resolver có trạng thái `ok`, `unavailable`, `unknown`; alias được canonicalize trước khi lưu requirements. Ví dụ `máy tính xách tay` -> `laptop`, lưu thêm `category_input` để giữ input gốc. Discovery dùng canonical category. Category alias nhận diện được nhưng không có trong active catalog bị từ chối; category Gold mới chưa có metadata vẫn được giữ nguyên generic.

Filter allowlist data-driven đã có từ trước trong `src/shopping_workflow/retrieval/filter_fields.json`; field không được allowlist theo category bị fail-closed.

Test trực tiếp liên quan đã chạy: `54 tests`, `53 passed`, `1 skipped` (sample path). Full suite sandbox không chạy được do thiếu `langgraph`; chạy full bằng Python local 3.13.

## 5. Vấn đề còn tồn tại / chưa được phép kết luận

- Chưa xác minh live Gate 1 trên Neon từ môi trường có psycopg.
- Chưa biết ranking hiện tại có tốt hơn baseline đơn giản hay chưa.
- Chưa chứng minh agent đưa ra lựa chọn giống cách con người cân đo; hiện hard filter mạnh nhưng retrieval/RRF chưa có bước deliberation/use-case weighting sâu.
- Chưa có `compare_products` chuyên biệt.
- Chưa có rationale structured gồm match reasons/trade-offs/unknowns được tạo và validate đầy đủ.
- `GoldPgRepository.get_documents()` hiện deferred/trả rỗng; RAG/evidence mới chạy tốt trên fixture documents, chưa có document read model thật trong Neon.
- Chưa có `get_offers` riêng để trả seller/source URL đầy đủ; không được tự nói “nên mua ở đâu” nếu Gold thiếu seller/link.
- Category taxonomy còn phẳng và lẫn category rộng/chi tiết/marketing: `monitor`/`computer_monitors`, `camera`/`cameras`, `components`/`computer_components`/`pc_components`, `apple`, `clearance_items`... Không tự tạo parent-child hoặc merge khi DE chưa cung cấp taxonomy.
- Registry v2 trong commit `fe360e4` vẫn là draft/PENDING; registry production đang dùng `20112026`. A2/A6 và ops fields theo memory/handoff vẫn là phần cần DE chốt.

## 6. Quan điểm đã chốt về RAG và tư vấn chuyên sâu

RAG là cần thiết để tư vấn sâu hơn, nhưng không thay thế catalog/logic. Tách nguồn:

- giá, stock, thông số cấu trúc: catalog/offer/attribute;
- manual, hướng dẫn, bảo hành, review: documents/evidence;
- heuristic ngành (ví dụ OLED cho phòng tối, color gamut cho đồ họa): advisory corpus riêng, không giả làm product evidence.

Không đưa LLM-generated `pros_cons` vào Gold như fact. Nếu cần derived product profile về sau, phải là AI-owned document, gắn snapshot/registry/input hash, groundedness check và đánh dấu generated.

Để chatbot cân nhắc như người mua, hướng đã thống nhất:

```text
hard filter
  -> candidate retrieval
  -> comparison/deliberation table
  -> optional use-case heuristics/RAG
  -> rationale: matched facts + trade-offs + unknowns
  -> LLM explanation
```

Có thể thêm LLM rerank sau khi benchmark chứng minh cần, nhưng chưa tự động thêm cross-encoder/vector DB/infra mới. Reranker không được đưa product vi phạm hard constraint trở lại.

## 7. Việc nên làm tiếp theo

Ưu tiên theo thứ tự:

1. Chạy live `tests/test_neon_readonly_smoke.py` trên local với role `ai_readonly`; xác nhận run 6 và data source không fallback fixture.
2. Hoàn thiện category metadata/alias từ danh sách 38 category thật và xử lý ambiguity an toàn (hỏi lại hoặc candidate set, không tự đoán).
3. Bổ sung/read-only test category trên Neon: `known_categories`, product/offer/purchasable counts, attribute coverage.
4. Xây `compare_products` deterministic: lấy cùng fields cho 2–3 product, thiếu field giữ unknown, không bịa.
5. Xây rationale structured từ requirements + comparison table: matched facts, trade-offs, unknowns; validator kiểm tra product/field/value provenance.
6. Benchmark retrieval/ranking trên nhiều category và so với baseline giá/attribute đơn giản trước khi thêm LLM reranker.
7. Chốt document contract với DE rồi nối documents thật vào `GoldPgRepository`; sau đó mới đánh giá RAG/manual/review.
8. Chạy full suite trên máy local Python 3.13 và cập nhật `PROJECT_HANDOFF.md`/`NEXT_AI_PROMPT.md` sau các mốc lớn.

## 8. Cách khởi động phiên mới

Đọc theo thứ tự:

1. `docs/PROJECT_HANDOFF.md`
2. `README.md`, `docs/ARCHITECTURE.md`, `docs/RETRIEVAL.md`, `docs/API.md`, `docs/TESTING.md`
3. file này
4. `git status`, `git diff`, source/tests liên quan

Không đọc/in secrets. Không gọi Gemini/API có phí chỉ để smoke tài liệu. Giữ các thay đổi chưa commit. Khi bắt đầu việc mới, phân biệt rõ: đã chạy, test offline, live smoke, ý tưởng và phần chưa làm.

## 9. Milestone tiếp theo đã hoàn thành sau Gate 1

Gate 1 đã được xác nhận live trên Neon bằng role `ai_readonly`: 4/4 test pass. Run 6 và row counts thực tế khớp kỳ vọng: `catalog_product=26299`, `catalog_offer=5675`, `catalog_attribute=31576`. Read-only smoke cũng kiểm tra inventory category, repository và ProductTools; không dùng fixture fallback.

Đã triển khai `compare_products` deterministic trong `ProductTools`. Tool nhận 2–3 product IDs, yêu cầu cùng category, lấy field mặc định từ application capability metadata, lấy giá từ offer VND đang `IN_STOCK`, và giữ field thiếu là `None` kèm `unknown_fields`. Tool không tự suy diễn suitability, không gọi LLM và chỉ được graph cho phép dùng product thuộc discovery pool mới nhất.

Graph hiện lưu bảng comparison trong state và đính kèm vào response cuối. Discovery hoặc cập nhật requirements mới xóa comparison cũ để tránh dùng dữ liệu stale. `finish_response` hỗ trợ rationale tùy chọn gồm `matched_facts`, `trade_offs`, `unknowns`; validator kiểm tra product ownership và matched fact phải khớp catalog.

Local verification sau sửa test: nhóm Advisor + ProductTools đạt **30 tests pass**. Neon read-only smoke đạt **4/4 pass**. Chưa coi compare/rationale là benchmark chất lượng tư vấn; đây mới là deterministic foundation và provenance validation. Chưa có document read model thật, offer seller/source URL đầy đủ, hay benchmark ranking.

Bước tiếp theo hợp lý: chạy full suite và rà lại API/session persistence với response mới; sau đó bổ sung benchmark compare/rationale trên nhiều category có dữ liệu Neon trước khi cân nhắc reranker hoặc RAG documents thật.
