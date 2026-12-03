# Shopping Advisor Agent

AI tư vấn sản phẩm CNTT theo hướng một agent sử dụng tools, retrieval và evidence.
Agent LangGraph gọi Gemini qua REST; CLI/API mặc định dùng fixtures, có thể chọn PostgreSQL
Gold serving store bằng `--repository gold`. Gold path đã smoke-test end-to-end trên sample
100 laptop và PostgreSQL local; đây chưa phải tích hợp trực tiếp Lakehouse/production.
Category **data-driven**: AI chấp nhận mọi category code; pool lấy từ dữ liệu
(`known_categories` của repository), filter thì fail-closed theo allowlist
từng category trong `retrieval/filters.py` (laptop/wifi đã map; category khác
chạy với `price_vnd`/`brand`), registry mở rộng khi DE map spec_name mới —
agent/tools không hardcode category. Job sync có `COPY` fast path (psycopg, dữ
liệu full) + INSERT fallback cho tests offline.
Gemini đã chạy thử với fixtures và Gold sample; tests tự động không gọi Gemini.

Gold integration hiện dùng file sample JSON + PostgreSQL local làm serving read-model.
Đây **không phải kết nối trực tiếp Lakehouse/Gold production**; registry còn draft,
export thiếu `gold_snapshot_id` và chưa có DE sign-off. Xem
[Gold data contract](docs/DATA_CONTRACT.md) và [kết quả test](docs/TESTING.md).

## Context và bàn giao

Dự án đang vừa triển khai vừa phát triển; kiến trúc, contract và lộ trình còn có
thể điều chỉnh theo dữ liệu và kết quả thử nghiệm. Hướng hiện tại là một agent
với tools/evidence, chưa phải đặc tả cuối cùng.

- [Bàn giao đầy đủ: ý tưởng, các giai đoạn, trạng thái và phần còn mở](docs/PROJECT_HANDOFF.md)
- [Prompt để chuyển sang AI khác](docs/NEXT_AI_PROMPT.md)

Working tree có các thay đổi chưa commit từ quá trình phát triển; chỉ clone bản
Git cũ có thể thiếu implementation hiện tại. Không chia sẻ `.env` hoặc `.cache`.

## Cấu trúc

```text
src/shopping_workflow/
├── __main__.py             # Entry point product tools
├── cli.py, config.py       # Chat CLI và cấu hình .env
├── agent/                  # Advisor, LangGraph, prompt, presentation
├── tools/                  # ProductTools, repository contract, fixture adapter
├── retrieval/              # Hard filters, lexical expansion, discovery RRF
├── evidence/               # Ingest JSON/JSONL, local/vector search, provider factory
├── integrations/           # Gemini REST chat, embeddings và cache
├── schemas/                # Tool, requirements, response, runtime validation
├── api/                    # FastAPI, SQLite session store, server CLI
├── gold/                   # EAV parser, PG schema/sync/repository adapter (optional)
└── fixtures/catalog.json   # 6 laptop + 12 tài liệu hoàn toàn hư cấu

tests/                      # 11 file, 120 tests (bao gồm Gold parser/sync/PG integration)
docs/                       # Bàn giao, kiến trúc, retrieval, API và kiểm thử + Gold contract
```

## Chạy thử

Python >= 3.11. Cài dependency vào môi trường riêng trước:

```bash
python3 -m venv .venv
.venv/bin/python -m pip install -e .
```

Các lệnh dưới dùng Python trong môi trường đó. Từ thư mục gốc:

```bash
PYTHONPATH=src .venv/bin/python -m shopping_workflow discover_products --input '{"category":"laptop","hard_constraints":{"min_ram_gb":16,"max_price_vnd":20000000},"soft_intents":["lập trình web"]}'
PYTHONPATH=src .venv/bin/python -m shopping_workflow inspect_products --input '{"product_ids":["fixture-laptop-code"],"intents":["pin"]}'
PYTHONPATH=src .venv/bin/python -m unittest discover -s tests -v
```

Cũng có thể chạy `python3 -m shopping_workflow.tools` với cùng arguments.
Fixtures chỉ kiểm tra contract và luồng. Local discovery kết hợp từ khóa mở rộng
và hướng ưu tiên thuộc tính (hiện có trọng lượng) bằng rank fusion. Chọn `--retrieval gemini` để thêm kênh vector. Điểm retrieval không phải
mức phù hợp cá nhân hoặc bằng chứng sản phẩm đáp ứng nhu cầu.

## Tài liệu

- [Kiến trúc và lộ trình](docs/ARCHITECTURE.md)
- [Kết quả kiểm thử và giới hạn](docs/TESTING.md)
- [API chat và lưu phiên](docs/API.md)
- [Retrieval local và pipeline evidence](docs/RETRIEVAL.md)
- [Contract và hướng dẫn tools](src/shopping_workflow/tools/README.md)

## Thay đổi kiến trúc

Đã bỏ package `smart_store_ai`, workflow Node 1/2, các compatibility imports và
CLI cũ. Không còn chạy kiểu `--category ... --constraints ...`; dùng tên tool
và `--input` như trên. Các tài liệu/ảnh mô tả kiến trúc cũ đã được thay bằng
`docs/ARCHITECTURE.md`. Chưa tạo các file agent trống để tránh nhầm với phần đã chạy.

## Chạy agent hội thoại

Gemini dùng REST, không cần SDK Gemini. OpenRouter dùng REST API tương thích OpenAI và được chọn bằng `LLM_PROVIDER=openrouter`; workflow giữ nguyên định dạng nội bộ. Agent cần LangGraph theo `pyproject.toml`.
Copy `.env.example` thành `.env`, điền `GEMINI_API_KEY`/`GEMINI_MODEL` hoặc `OPENROUTER_API_KEY`/`OPENROUTER_MODEL`; nếu
dùng Gold, thêm `GOLD_PG_DSN` với DSN PostgreSQL hợp lệ. CLI tự đọc `.env` trong
thư mục làm việc; biến môi trường đã export có ưu tiên cao hơn.
Không commit key trong `.env.example`. Chọn model hỗ trợ function calling.
Các thư viện không tự đọc file cấu hình; khi dùng Python API, gọi `load_env()`
hoặc truyền key/model qua môi trường.

```bash
PYTHONPATH=src .venv/bin/python -m shopping_workflow.cli
PYTHONPATH=src .venv/bin/python -m shopping_workflow.cli --query 'Laptop dưới 20 triệu, ưu tiên nhẹ' --json
```

`/new` bắt đầu phiên mới, `/quit` thoát. Lịch sử chỉ ở RAM trong phiên hiện tại.
Chat gửi nội dung hội thoại và fixture tool results đến Gemini, có phát sinh
chi phí API theo tài khoản. Không đọc credentials ngoài `.env` hoặc biến môi trường được chỉ định.

### Các phần mới

- `agent/advisor.py`: public API, phiên hội thoại và gọi graph.
- `agent/graph.py`: StateGraph với các node `advisor`, `tools`, `validate_response`.
- `agent/prompts.py`: quy tắc tư vấn, hỏi lại và sử dụng evidence.
- `integrations/gemini.py`: REST adapter, timeout, giữ nguyên model parts/signatures.
- `schemas/response.py`: structured response qua tool `finish_response`.
- `schemas/validation.py`: runtime validator cho subset JSON Schema đang sử dụng.
- `tests/test_advisor.py`: model/script và transport giả lập, không gọi mạng.

Mỗi lượt tối đa mặc định 8 bước model, 16 tool calls; mỗi request Gemini timeout
30 giây. Giới hạn lịch sử bằng số ký tự là proxy đơn giản, chưa phải token budget.
Khi lỗi/vượt giới hạn trả kết quả an toàn; lượt thất bại không ghi vào lịch sử.
Giới hạn input 8.000 ký tự. CLI session chỉ ở RAM; API có SQLite persistence và chặn lượt đồng thời trong cùng phiên.

Validation kiểm tra schema, ID thuộc pool gần nhất và evidence đúng sản phẩm.
Nó chưa xác minh mọi nhận định trong `answer` hoặc model có trích đúng yêu cầu
người dùng hay không; cần bộ đánh giá và dữ liệu thật trước production.
Chưa có retry tự động, streaming, personalization hoặc kiểm tra freshness.

Tham khảo API: [Gemini function calling](https://ai.google.dev/gemini-api/docs/function-calling).

## Graph điều phối

```text
START → advisor
           ├── tool calls → tools → advisor
           ├── finish_response → validate_response
           │                        ├── hợp lệ → END
           │                        └── sai → advisor
           └── lỗi / vượt giới hạn → END
```

`Advisor.graph` là compiled StateGraph, hỗ trợ `invoke`/`stream` của LangGraph.
Messages giữ nguyên định dạng Gemini và thought signatures. Các channel state
được cập nhật bằng phép thay thế; không cộng dồn lại cả history qua reducer.
Graph có recursion limit bổ sung bên cạnh giới hạn số lần gọi model/tools.
Chưa cấu hình checkpointer: `Conversation` vẫn giữ lịch sử trong RAM và chỉ
commit lượt thành công. Mỗi lượt tạo lại pool/evidence để tránh dùng kết quả cũ.

Tham khảo: [LangGraph StateGraph](https://reference.langchain.com/python/langgraph/graph/state/StateGraph).

## Yêu cầu qua nhiều lượt và thẻ sản phẩm

Agent gọi `update_requirements` ở đầu mỗi lượt trước khi dùng product tools.
Đây là tool quản lý state trong graph, không phải truy vấn catalog.

```json
{
  "category": "laptop",
  "hard_constraints": {"max_price_vnd": 20000000, "min_ram_gb": 16},
  "soft_intents": ["nhẹ để đi học"]
}
```

- Lượt sau giảm ngân sách: patch `hard_constraints.max_price_vnd`; RAM được giữ.
- Bỏ điều kiện: `remove_hard_constraints: ["min_ram_gb"]`.
- `soft_intents` thay cả danh sách; `[]` xoá mọi soft intent.
- `{}` xác nhận giữ nguyên yêu cầu. Category chưa rõ thì hỏi lại.
- Patch không hợp lệ không sửa yêu cầu; đồng thời vô hiệu pool cũ để tránh đề xuất sai.
- Mọi patch thành công tăng revision và làm mất hiệu lực pool/evidence hiện tại.
- Discovery tự nhận hard/soft từ state. Nếu model truyền lại mà khác state, bị từ chối.
- Conversation chỉ commit cả messages và requirements khi lượt hoàn tất hợp lệ.

Output backend thêm `requirements` và `product_cards`, ngoài các trường model trả.
Mỗi card chứa product_id, name, brand, offer, attributes và is_mock sao chép từ
catalog. Frontend nên lấy giá/thông số từ cards. CLI cũng in các cards này.
Kiểm tra bổ sung bắt lỗi trọng lượng dạng số + kg trong reason (13 kg so với 1.3 kg).
Đây không phải bộ kiểm tra mọi con số hoặc lập luận trong answer; phần prose vẫn
cần đánh giá bám nguồn. Model không được đưa số chênh lệch trọng lượng vào reason.
State có cấu trúc chưa đảm bảo model hiểu đúng lời người dùng: việc dịch câu tự
nhiên thành patch vẫn do model thực hiện, cần kiểm thử và có thể hỏi lại.

## Nạp tài liệu và retrieval local

Hiện chưa có tài liệu thật, tiếp tục fixtures. Có thể tạo passage export JSONL
bằng `python -m shopping_workflow.evidence` và truyền `--evidence-file` vào tool
CLI hoặc chat CLI. Xem `docs/RETRIEVAL.md` để chạy đầy đủ.

- Tìm query có/không dấu và một số từ đồng nghĩa Việt–Anh có kiểm soát.
- Ưu tiên nhẹ dùng weight_kg, không phụ thuộc mô tả marketing có ghi chữ "nhẹ".
- metadata.evidence_status tách lỗi tài liệu khỏi nguồn sản phẩm.
- Nguồn/provenance/mode mock được kiểm tra; không trộn tài liệu thật vào fixtures.
- Gemini embeddings đã triển khai và thử thật; dùng `--retrieval gemini`.
- Mặc định local; chưa dùng Sentence Transformers, chưa có vector database.

## Chạy chat với Gemini embeddings

```bash
PYTHONPATH=src .venv/bin/python -m shopping_workflow.cli --retrieval gemini
```

Embeddings dùng chung GEMINI_API_KEY, model riêng GEMINI_EMBEDDING_MODEL (mặc định
`gemini-embedding-001`). Cache tại `.cache/shopping/embeddings.sqlite3`, không commit.
Đã thử live discovery và inspection với fixtures; tìm lặp lại sử dụng cache.
Xem `docs/RETRIEVAL.md` về dữ liệu gửi đến API, ngưỡng similarity và giới hạn hiện tại.

## API cho frontend

```bash
.venv/bin/python -m pip install -e '.[api,test]'
PYTHONPATH=src .venv/bin/python -m shopping_workflow.api --retrieval gemini
```

Server mặc định localhost:8000, Swagger tại `/docs`. Có tạo phiên/token, gửi tin,
đọc lịch sử phân trang và xoá phiên. SQLite lưu hội thoại và yêu cầu qua restart;
request ID chống gọi lại lượt đã hoàn tất, version/lease chống ghi đè phiên.
Token phiên ẩn danh chưa thay thế đăng nhập người dùng. Xem `docs/API.md` trước khi
kết nối frontend hoặc triển khai ngoài localhost. Server chưa có streaming.
