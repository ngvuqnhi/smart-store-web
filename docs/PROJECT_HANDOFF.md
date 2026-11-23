# Bàn giao context — ChatbotRecommendation_LakeHouse

Cập nhật: **22/11/2026 (DE approve registry + Gold PG demo chạy thật)**. Nền: bản 20/11/2026 (Gold sample + PG serving store) và 31/10/2026. Đây là ảnh chụp trạng thái và lịch sử lựa chọn để tiếp tục phát triển, không phải đặc tả cuối cùng.

## 1. Cách hiểu dự án và cách làm việc

Dự án xây AI tư vấn mua sản phẩm CNTT trong bối cảnh hệ thống thương mại điện tử / Data Lakehouse. Mục tiêu là trò chuyện để hiểu nhu cầu, chủ động tìm thông tin, đưa nhiều phương án có đánh đổi và điều chỉnh khi người dùng đổi ý. Không chỉ trả danh sách khớp bộ lọc. Cá nhân hóa là định hướng quan trọng nhưng chưa triển khai.

**Dự án vừa triển khai vừa phát triển.** Kiến trúc, schema, model, retrieval, tiêu chí đánh giá và thứ tự công việc có thể điều chỉnh theo dữ liệu và thử nghiệm. Implementation hiện tại là điểm xuất phát chạy được; không phải cam kết giữ nguyên. Người dùng từng yêu cầu không cố giữ code cũ nếu chiến lược khác phù hợp hơn.

Ưu tiên trao đổi bằng tiếng Việt, giải thích ý tưởng và luồng chạy rõ ràng. Người dùng đang ôn lại code sau một thời gian ít lập trình; khi hướng dẫn nên nối mục đích → luồng → vai trò module trước khi đi sâu cú pháp.

## 2. Phạm vi thực tế ở thời điểm bàn giao

| Thành phần | Trạng thái |
|---|---|
| AI core Python | Có, package `shopping_workflow` |
| Một agent LangGraph + Gemini REST | Đã triển khai, tài liệu có ghi smoke test thật trước đây |
| Product tools | `discover_products`, `inspect_products` chạy độc lập |
| State yêu cầu nhiều lượt | Có, patch/merge/remove, revision, kiểm soát pool |
| Catalog/evidence | 6 laptop + 12 tài liệu **hoàn toàn hư cấu** |
| Retrieval local | Chuẩn hóa tiếng Việt, mở rộng từ khóa, kênh trọng lượng, RRF |
| Gemini embeddings | Có, opt-in; cache SQLite; cosine search trong pool nhỏ |
| Ingestion evidence | JSON/JSONL, chia đoạn, nguồn, timestamp, hash, offsets |
| Chat CLI | Có; lịch sử trong RAM |
| Chat API FastAPI | Có; lưu phiên SQLite, token, idempotency, version/lease |
| Kiểm thử | 120 tests; full suite + CLI Gold xác nhận lại 22/11/2026 (không còn ResourceWarning); Gold PG integration 3/3 pass, không gọi Gemini |
| Gold serving adapter | `GoldPgRepository` + sync JSON→PostgreSQL; sample 100 laptop chạy end-to-end local, không đọc Ozone/Iceberg trực tiếp |
| Frontend/Java integration | WebUI hiện có (repo riêng, không nằm trong working tree này — 22/11); chưa tích hợp với API/AI |
| Gold production integration | Chưa có: export full/trigger chưa nối; registry chờ DE duyệt; `gold_snapshot_id` thiếu trong sample; C1/C2 sign-off pending |
| Personalization/CF | Chưa có |
| Build PC/bundle solver | Chưa có |
| Triển khai production | Chưa có bằng chứng triển khai; hiện là local MVP |

Tên folder có “LakeHouse” không đồng nghĩa đã kết nối Lakehouse. Một số allowlist filter có category `wifi`, nhưng schema product tool, prompt và fixtures đang giới hạn laptop; đó chưa phải tính năng tư vấn Wi-Fi hoàn chỉnh.

## 3. Các giai đoạn đã đi qua

Các giai đoạn dưới là diễn biến triển khai, không phải roadmap bắt buộc phải quay lại làm theo. Lịch sử commit chỉ phản ánh một phần; nhiều thay đổi mới đang nằm trong working tree.

1. **Bối cảnh web/Java ban đầu.** Repo từng chứa Spring Boot/Thymeleaf. Người dùng yêu cầu chuyển AI sang Python; Java dự kiến đảm nhiệm web/API tích hợp về sau. Hiện FastAPI phục vụ thử nghiệm AI, chưa chốt kiến trúc tích hợp Java cuối cùng.
2. **Prototype cold-start hybrid recommender.** Package cũ `smart_store_ai`: hard filtering → content/use-case score → business/data score → Top-K và giải thích. Baseline từng là 70% content + 30% business/data; CF chưa bật. Đây là lịch sử, **không phải thuật toán đang chạy**.
3. **Workflow Node 1/2 và thảo luận thiết kế lại.** Từng tách intent parser và product retriever. Sau đó chuyển sang agent tư vấn để linh hoạt hỏi lại, gọi tools và cân nhắc lựa chọn. Các module Node 1/2 cũ đã được loại khỏi working tree.
4. **Làm tools trước, dùng fixtures.** Viết contract/schema, discovery và inspection theo contract logic dự kiến vì Lakehouse chưa sẵn sàng. Dọn code/tài liệu kiến trúc cũ theo yêu cầu trước đây của người dùng.
5. **Nối Gemini và CLI.** Ban đầu có vòng lặp Python; sau yêu cầu tích hợp LangGraph đã chuyển sang `StateGraph`, thêm structured final output, validation, giới hạn calls/steps và timeout.
6. **State nhiều lượt và cards.** Yêu cầu được lưu có cấu trúc, discovery lấy điều kiện từ state. Backend tạo thẻ sản phẩm từ catalog. Lỗi live trước đây ghi 1,3 kg thành 13 kg dẫn đến kiểm tra trọng lượng trong reason; chưa phải fact-check toàn bộ câu trả lời.
7. **Evidence ingestion và retrieval local.** Nạp JSON/JSONL, giữ provenance, mở rộng query Việt–Anh, ưu tiên nhẹ bằng thông số và rank fusion. Không loại sản phẩm chỉ vì thiếu evidence.
8. **Gemini embeddings opt-in.** Người dùng đã chọn cho phép thử với fixtures. Có cache, cosine search trong eligible pool, semantic + lexical + attribute fusion; lỗi discovery semantic giữ local fallback có cảnh báo.
9. **API chat và persistence.** FastAPI + SQLite, tạo/đọc/xóa phiên, gửi tin, token, lịch sử phân trang, idempotency, version và lease. Chưa có frontend, account auth hoặc checkpoint giữa node.
10. **Bàn giao (31/10/2026).** Rà source, tài liệu, Git và các chat liên quan; chỉnh mô tả lỗi thời, tổng hợp bối cảnh và chạy lại 77 tests. Không gọi Gemini, không triển khai server public.
11. **Gold serving layer trên sample (20/11/2026).** Nhận câu trả lời DE + bộ mẫu 100 laptop; chốt hướng PostgreSQL làm serving store ngay từ demo (DATA_CONTRACT §4b). Xây module `src/shopping_workflow/gold/`: registry draft + parser EAV fail-closed + DDL 4 bảng + sync job JSON→PG + adapter `GoldPgRepository` + CLI/API flag `--repository gold`. Chạy thật trên PostgreSQL local: sync 100/100/1.685, 59 eligible; 3 integration tests pass; CLI trả cards từ PG. Registry và export vẫn chờ DE sign-off.
12. **Mở khóa multi-category (22–23/11/2026).** 22/11: loại 5 điểm hardcode laptop. 23/11: chuyển sang model **category data-driven** — `discover_products` chấp nhận mọi category code, repository báo `known_categories` từ data (1 query PG có cache / scan fixture), prompt inject danh sách category theo data source; filter fail-closed theo 3 mức: allowlist `CATEGORY_FIELDS` (laptop/wifi dùng field riêng), category khác chỉ generic `price_vnd`/`brand`, registry field chưa map thì reject kèm gợi ý. `sync.py` thêm **COPY fast path** (psycopg, cho Gold full ~450k dòng) + INSERT fallback cho fake-cursor tests; `category_code` thiếu giờ là `unknown` (không còn default laptop). +11 tests (120 → 131, chạy full trên máy local). Registry laptop-only vẫn là ràng buộc dữ liệu (do DE map thêm khi mở danh mục); pre-filter pushdown SQL + benchmark chờ DE đổ Gold full.

## 4. Kiến trúc hiện tại và phân công model/code

```text
CLI hoặc HTTP API
       ↓
Conversation (messages + requirements)
       ↓
Advisor.respond → LangGraph
       ↓
advisor ── tool calls → tools ──→ advisor
       └── finish_response → validate_response
                                  ├── hợp lệ → END
                                  └── sai → advisor (có giới hạn)
       ↓
Structured response + requirements + product_cards
       ↓
CLI hiển thị / API lưu lượt vào SQLite và trả cho client
```

- **LLM:** hiểu lời người dùng, tạo patch yêu cầu, chọn tool, đọc thông tin, so sánh và diễn đạt đánh đổi.
- **Code:** validate schema/arguments, áp hard constraints, chọn offer hợp lệ, retrieval/rank fusion, kiểm tra IDs/evidence, tạo cards, giới hạn vòng lặp và lưu phiên.
- **RAG:** cung cấp các đoạn tài liệu liên quan để model đọc qua tools. Discovery có thể dùng semantic signal; inspection cung cấp evidence chi tiết.
- **LangGraph:** điều phối ba node `advisor`, `tools`, `validate_response`. Các tool không phải agent độc lập. `finish_response` được xử lý ở nhánh validation, không phải một node tra catalog.

Không còn bắt buộc LLM chỉ diễn đạt sau một ranker 70/30 như prototype cũ. Hiện code tìm/xếp pool, agent chọn phương án trong pool dựa trên thông tin đã có. Đây chưa phải bảo đảm agent chọn tốt nhất.

### Yêu cầu nhiều lượt

Mỗi lượt trước product tools, model phải gọi riêng `update_requirements`:

```json
{
  "category": "laptop",
  "hard_constraints": {"max_price_vnd": 20000000, "min_ram_gb": 16},
  "soft_intents": ["lập trình web", "nhẹ để đi học"]
}
```

- `hard_constraints` merge theo key; `remove_hard_constraints` bỏ điều kiện được chỉ định.
- `soft_intents` thay toàn bộ danh sách khi được truyền; phải giữ các ý cũ còn hiệu lực.
- `{}` xác nhận giữ nguyên; patch hợp lệ tăng revision và vô hiệu pool/evidence.
- Discovery nhận điều kiện từ state; model truyền điều kiện khác state sẽ bị từ chối.
- Chỉ commit messages/requirements khi lượt agent hoàn tất hợp lệ.
- Mỗi lượt bắt đầu với pool/evidence mới; đề xuất phải thuộc pool discovery gần nhất, citations phải đúng sản phẩm và được inspect trong lượt.

Ví dụ đã thử trước đây: ngân sách 20 → 18 triệu vẫn giữ RAM ≥16 GB, tìm lại và không chọn máy 19 triệu.

### Hai product tools

`discover_products(category, hard_constraints, soft_intents, limit)`:

- Lọc sản phẩm active và offer IN_STOCK, stock > 0, giá VND nguyên dương.
- Chọn offer hợp lệ rẻ nhất của từng sản phẩm; hòa giá theo offer ID.
- Áp hard filters trước final top-k; local lexical/attribute và semantic nếu bật được hợp nhất bằng RRF.
- `retrieval_signals`/score chỉ mô tả độ liên quan/thứ hạng tìm kiếm, không phải xác suất hoặc điểm phù hợp cá nhân.

`inspect_products(product_ids, intents, evidence_limit)`:

- Trả thông số/offers, unknown IDs và evidence theo chủ đề.
- `intents` ở đây là **chủ đề cần tra cứu**, không chỉ sở thích: pin, cổng kết nối, nâng cấp RAM, mô tả…
- Không truyền intents thì vẫn có catalog details nhưng không tìm evidence.
- Lỗi evidence vẫn giữ details, kèm trạng thái/warning; thiếu evidence không đồng nghĩa sản phẩm không phù hợp.

Output cuối có status, answer, selected_products; backend thêm requirements, product_cards và metadata. Các status hiện có: recommended, clarification_needed, no_match, insufficient_evidence, source_unavailable. Frontend nên lấy giá/thông số từ cards.

## 5. Các ý tưởng đã bàn nhưng còn mở

### Tư vấn theo nhu cầu mềm

Kết hợp **tạo pool tốt** với **đọc căn cứ rồi so sánh**. Semantic search và “filter then reason” giải quyết hai bước khác nhau. Không chỉ lấy máy rẻ nhất rồi để LLM chọn; cũng không coi top vector similarity là máy tốt nhất.

- “Nhẹ” có thể so bằng weight; “pin tốt” cần thời lượng và điều kiện đo, không chỉ Wh.
- “Lập trình mượt” phụ thuộc workload, CPU/RAM và benchmark; hiện dữ liệu còn thiếu.
- “Sang trọng” là chủ quan; mô tả, ảnh và sở thích có thể giúp, không tự suy ra từ vật liệu hay nhãn gaming/business.
- Nhu cầu mềm không tự thành ngưỡng cứng. Chỉ chuyển khi người dùng yêu cầu rõ.
- Bảng căn cứ theo từng sản phẩm/tiêu chí và reranker là hướng có thể bổ sung, chưa triển khai thành hệ thống đánh giá đầy đủ.

### RAG, nội dung crawl và nguồn trái chiều

RAG có thể cung cấp mô tả, manual, benchmark, bảo hành hoặc review; không bị giới hạn vào soft intents. Thông số/giá có cấu trúc nên đọc trực tiếp từ catalog. Review ngắn có thể giữ nguyên; tài liệu dài chia đoạn nhưng không tách kết quả đo khỏi điều kiện đo.

Không bắt buộc PDF/HTML: text sạch được crawler đưa vào JSON/JSONL/Lakehouse đã phù hợp. Pipeline hiện không tự crawl hoặc đọc PDF/HTML. Đừng chỉ giữ bản tóm tắt do LLM tạo; cần giữ tài liệu gốc, product/variant ID, loại nguồn và thời điểm.

Nhiều review trái chiều là tình huống đã được thảo luận, **chưa có conflict-resolution pipeline hoàn chỉnh**. Hướng phát triển: kiểm tra đúng biến thể, tác vụ/điều kiện, thời điểm và nguồn; truy xuất các góc nhìn; trình bày mâu thuẫn/độ chắc chắn thay vì tự lấy đa số hoặc bịa tỷ lệ khen/chê. Nội dung phủ định như “chưa có kiểm thử pin” vẫn có thể rất liên quan tới query pin.

### Cá nhân hóa

Có thể dùng sở thích khai báo, yêu thích và hành vi đã tổng hợp để bổ sung cả retrieval lẫn so sánh. Yêu cầu hiện tại ưu tiên hơn lịch sử suy ra; lịch sử không tự thành hard constraint. Backend phải xác định danh tính và quyền truy cập, không cho model tùy chọn user ID. `get_user_preferences` và CF mới là ý tưởng, chưa có implementation.

CF chỉ nên thử khi có dữ liệu tương tác đủ chất lượng và evaluation tốt hơn baseline; không bật chỉ vì có vài events hoặc chạy đủ lâu. ALS/LightFM từng được nhắc như ứng viên nghiên cứu, chưa phải lựa chọn cuối.

### Nhiều category, bundle và multi-agent

Mở rộng laptop sang router/Wi-Fi, SSD, màn hình… cần registry thuộc tính/đơn vị/kiểu dữ liệu theo category, không để model tạo cột SQL tùy ý. Build PC/bộ mạng cần solver bằng code cho tương thích và tổng ngân sách. Chưa hỗ trợ các luồng này.

Một agent nhiều tools là lựa chọn hiện tại. Multi-agent chỉ cân nhắc khi nhiệm vụ độc lập đủ rõ và đo được lợi ích về chất lượng/thời gian/chi phí. Không mặc định thêm agent khi thêm tool.

## 6. Dữ liệu và phối hợp với DE

**Cập nhật Gold (20/11/2026):** Chưa có contract production sign-off. Sample JSON 100 laptop đã sync vào PostgreSQL local; DE boundary vẫn là export JSON + snapshot metadata, không phải Python code sharing. `docs/DATA_CONTRACT.md` §4b và `docs/SPEC_REGISTRY_DRAFT.md` là hai tài liệu cần DE review; registry draft chưa được coi là chuẩn nghiệp vụ. Sample thiếu `gold_snapshot_id`; trước audit đầy đủ cần DE thêm key đó. `catalog_product`/`catalog_offer`/`catalog_attribute` + `sync_run` là schema của AI serving store, không phải DDL Gold/Iceberg.

Chưa coi tên bảng/cột hay fixtures là contract vật lý đã chốt. `CatalogRepository` trong `tools/catalog.py` là interface logic: `list_products(category)`, `get_products(product_ids)`, `get_documents(product_ids)`, `name`, `is_mock`.

Những điểm cần làm rõ khi nối nguồn thật:

- ID product/variant/offer/document và cách mapping giữa nguồn.
- Category, attribute registry, kiểu dữ liệu, đơn vị, null và quy tắc validation.
- Giá/currency/tồn kho, định nghĩa offer hợp lệ, nguồn và thời điểm cập nhật.
- Freshness SLA, lineage, schema version, delivery/snapshot và access.
- Tài liệu đúng sản phẩm, text sạch, document type, source URL, timezone và mock flag.
- Quyền sử dụng/thu thập dữ liệu và event taxonomy nếu làm cá nhân hóa.
- Sample catalog + documents cùng ID để viết adapter và contract tests.

Không trộn real documents với fixture catalog hoặc ngược lại. Contract hiện phù hợp tập nhỏ; catalog lớn cần query pushdown/pagination/index. Kiểm tra URL/timestamp đúng định dạng chưa chứng minh thông tin đáng tin.

## 7. Bản đồ source và tài liệu

```text
README.md                     Cửa vào, cài đặt, lệnh chạy
pyproject.toml                Python/dependencies và optional extras
.env.example                  Mẫu biến cấu hình không có secrets
src/shopping_workflow/
  __main__.py                 Entry point product tools
  cli.py, config.py           Chat CLI, đọc .env
  agent/                      Advisor, graph, prompt, cards/validation trọng lượng
  tools/                      ProductTools, repository protocol, fixture adapter, tool CLI
  schemas/                    Tool/requirements/final schema, runtime validator
  retrieval/                  Hard filters, query expansion, discovery RRF
  evidence/                   Ingestion JSON/JSONL, local/vector search, provider factory
  integrations/               Gemini REST chat và embeddings/cache
  api/                        FastAPI, SQLite SessionStore, server CLI
  gold/                       Gold serving store: registry draft, parser EAV,
                              pg_schema.sql, sync JSON→PG, PG adapter, factory
  fixtures/catalog.json       6 laptop + 12 documents hư cấu
tests/                        11 file, tổng 120 tests (77 tests cũ + 43 Gold;
                              3 PG integration tests skip khi thiếu
                              psycopg/DSN/sample)
docs/
  PROJECT_HANDOFF.md           Bản này: context, lịch sử, phần mở, bàn giao
  NEXT_AI_PROMPT.md            Prompt mở đầu để copy sang AI khác
  ARCHITECTURE.md              Tóm tắt kiến trúc đang triển khai và hướng tiếp
  RETRIEVAL.md                 Retrieval, ingest, cache và giới hạn
  API.md                      Endpoints, token, retry và persistence
  TESTING.md                  Kết quả offline và smoke tests lịch sử
  DATA_CONTRACT.md             Contract Gold (bổ sung mục 4b PG serving)
  SPEC_REGISTRY_DRAFT.md       Draft registry spec_name→attribute (chờ DE)
```

`tools/catalog.py` hiện gộp một số trách nhiệm; có thể tách repository/services/wrappers khi nguồn thật hoặc độ phức tạp tăng. Không cần tạo sẵn folder/module rỗng để giống kiến trúc mục tiêu.

## 8. Chạy và tiếp tục làm việc

Từ thư mục gốc, Python >=3.11:

```bash
python3 -m venv .venv
.venv/bin/python -m pip install -e '.[api,test]'
PYTHONPATH=src .venv/bin/python -m unittest discover -s tests -v
PYTHONPATH=src .venv/bin/python -m shopping_workflow discover_products --input '{"category":"laptop","hard_constraints":{"max_price_vnd":20000000,"min_ram_gb":16},"soft_intents":["nhẹ để đi học"]}'
```

Lần đầu mới copy `.env.example` sang `.env` rồi điền GEMINI_API_KEY và GEMINI_MODEL; **không ghi đè `.env` đã có**. GEMINI_EMBEDDING_MODEL cấu hình riêng, mặc định trong code là gemini-embedding-001. Không đưa key/giá trị `.env` vào tài liệu, prompt hoặc gói chia sẻ.

```bash
PYTHONPATH=src .venv/bin/python -m shopping_workflow.cli
PYTHONPATH=src .venv/bin/python -m shopping_workflow.cli --retrieval gemini
PYTHONPATH=src .venv/bin/python -m shopping_workflow.api
```

Gold serving store (data thật, không mock) — cần PostgreSQL local + optional extra:

```bash
.venv/bin/python -m pip install -e '.[gold]'    # psycopg (dev: ưu tiên psycopg[binary])
export GOLD_PG_DSN='postgresql://...:5433/gold_serving'
export GOLD_SAMPLE_PATH="$PWD/docs/ai_recommendation_laptops_sample_20261120.json"
PYTHONPATH=src .venv/bin/python -m shopping_workflow.gold.sync "$GOLD_SAMPLE_PATH" --dsn "$GOLD_PG_DSN"
PYTHONPATH=src .venv/bin/python -m unittest tests.test_gold_pg_integration -v
PYTHONPATH=src .venv/bin/python -m shopping_workflow.cli --repository gold --gold-dsn "$GOLD_PG_DSN" --query "..." --json
```

`--repository gold` (CLI) / `repository='gold'` (API `create_app`) chỉ đổi lớp repository; tools/agent/schemas giữ nguyên. Default vẫn `fixture`. CLI đóng PG connection khi thoát; API đóng sau mỗi turn (commit `b8ef66c`).

API mặc định localhost:8000, Swagger `/docs`; chat vẫn gọi Gemini dù retrieval=local. Product tools local và tests offline không cần model API. CLI/API đọc `.env`; khi dùng thư viện Python phải nạp cấu hình riêng hoặc truyền môi trường.

Embeddings dùng SQLite cache `.cache/shopping/embeddings.sqlite3`; API dùng `.cache/shopping/sessions.sqlite3`. CLI chat không tự lưu bền; API lưu trạng thái sau lượt hoàn tất, không phải LangGraph checkpointer/resume giữa node. API tạo Advisor qua factory theo request; CLI tái sử dụng Advisor trong vòng chat.

## 9. Giới hạn cần giữ trong đầu

- Schema validation không chứng minh model hiểu đúng lời người dùng hoặc mọi câu trong answer có căn cứ.
- Kiểm tra trọng lượng trong reason chỉ bắt một nhóm lỗi; chưa fact-check toàn bộ numbers/claims.
- Fixtures và smoke tests không đo chất lượng trên sản phẩm/người dùng thật.
- Local vocabulary không hiểu phủ định tổng quát. Trọng số RRF và ngưỡng cosine 0.3 là baseline chưa calibration; chưa có benchmark độc lập.
- Chưa có vector DB/ANN, retry API tự động, TTL cache, quota management, production observability hoặc freshness enforcement.
- Mặc định max 8 model steps, 16 tool calls; Gemini timeout 30 giây; history giới hạn theo ký tự, chưa theo token.
- API chỉ có session token ẩn danh, chưa account auth, rate limits, retention hoặc production deployment.
- Request idempotency tránh chạy lại lượt đã commit; crash sau external call trước DB commit vẫn có thể gọi API lại.

## 10. Việc tiếp theo — đề xuất, có thể đổi thứ tự

1. **Commit nhóm working tree hiện tại** (DDL migration + `write_to_pg` transaction fix + docs 20–22/11 + thay đổi TB→×1024): full 120 tests đã xác nhận 22/11 không còn ResourceWarning; xem `git diff` trước khi commit.
2. **Đóng 2 mục DE còn mở trong form phê duyệt:** A2 (quản trị sentinel theo source/spec) và A6 (quy tắc nhiều dòng cùng spec) chưa được tick; các trường ops §1 (cadence, đường dẫn export, retention, người duyệt/ngày) để trống; `gold_snapshot_id` vẫn thiếu trong export. Registry v20112026 đã được approve (A1/A3/A4/A5/C1/C2), nhưng khi A2/A6 chưa chốt thì hai quy tắc đó chỉ là *quy tắc tạm* của adapter, không phải chuẩn nghiệp vụ đã hiệu lực.
3. **Nối publish → serving:** DE cung cấp Gold full JSON export/schema version và trigger sau publish; AI sync cần staging/reconcile/atomic promote/rollback trước production.
4. **Chất lượng tư vấn:** tạo scenario độc lập cho patch correctness, hard constraints, candidate recall, groundedness/citation, nguồn thiếu/trái chiều, clarification, latency/cost. Smoke Gold hiện phát hiện free-text answer có thể nói nhầm dữ liệu là mock và tạo claims ngoài catalog.
5. **Multi-category & giải pháp:** code đã mở khóa theo allowlist `CATEGORY_FIELDS` (laptop + wifi, giai đoạn 12). Mở category mới = DE thêm mapping registry per-category + dữ liệu thật; pre-filter pushdown SQL chờ benchmark trên Gold full. 'Tư vấn giải pháp' (bundle/đa-category) chưa có code, cần scenario demo cụ thể trước khi thiết kế, không viết sẵn.
6. Chọn tiếp frontend + API hoặc cải thiện evidence theo mục tiêu; xác nhận vai trò Java/BFF trước khi viết trùng backend. Chỉ thêm pgvector khi có document/chunk và benchmark chứng minh lexical/embedding hiện tại chưa đủ.

Không diễn giải roadmap này thành quyết định đã chốt. Khi đổi kiến trúc, ghi lý do, phần tác động và cách kiểm chứng; cập nhật tài liệu theo code thực tế.

## 11. Git và cách chuyển sang AI khác

Git tại lần cập nhật docs 20/11/2026: `b8ef66c` (fix lazy imports + PG connection lifecycle) atop `d99377a` (Gold serving implementation) atop `70c3b75` (contract/registry docs). **Working tree vẫn dirty**: `pg_schema.sql`, `sync.py`, `tests/test_gold_sync.py` có các sửa đổi migration/transaction mới; `src/shopping_advisor_agent.egg-info/` là file build phát sinh, không phải source. Trước khi commit tiếp, kiểm tra `git status` và diff, giữ các thay đổi này.

Để chuyển context: gửi `NEXT_AI_PROMPT.md`, bản này và source/docs/tests/pyproject/.env.example của working tree hiện tại. Không gửi `.env`, `.venv`, `.cache`, session DB, embedding cache hoặc raw chat history. Nếu AI mới làm trực tiếp trên cùng folder, yêu cầu nó đọc Git status/diff trước khi sửa.

## 12. Nguồn tổng hợp và độ chắc chắn

Bản này đối chiếu source/tests/docs hiện tại, `git status`, `git log`, tài liệu cũ từ HEAD, cùng các phần lịch sử đã đọc của ba chat cùng project: **“Tìm hiểu flow shopping_workflow”**, **“Giải thích shopping_workflow”**, **“Kết nối repo smart-store-web”**. Không tuyên bố đã đọc toàn bộ mọi chat/attachment hoặc kiểm tra các repo khác.

Kết quả full suite 120/120 + 3 PG integration 3/3 được người dùng chạy trên máy local ngày 20/11/2026 (Python 3.13, PostgreSQL Docker) và **xác nhận lại ngày 22/11/2026: không còn ResourceWarning, CLI Gold hoạt động bình thường**. Ngày 22/11: DE gửi form phê duyệt (`docs/DE_REGISTRY_APPROVAL_20261120.md`) — A1/A3/A4/A5/C1/C2 approve, registry v20112026, TB→×1024 (parser cập nhật cùng ngày, kèm test `test_binary_tb_de_confirmed`); **A2/A6 chưa tick, trường ops §1 để trống** nên chưa gọi là sign-off đầy đủ. Smoke tests Gemini/embeddings/HTTP lịch sử không được chạy live lại. Không suy ra DE sign-off đầy đủ hay production readiness từ test pass; demo nội bộ scope mẫu đã được C2 approve, demo công khai cần A2/A6 + các trường ops + `gold_snapshot_id`.
