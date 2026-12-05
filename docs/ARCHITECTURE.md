# Kiến trúc AI Agent tư vấn sản phẩm CNTT

> Trạng thái hiện tại, không phải thiết kế đóng băng. Dự án vừa triển khai vừa
> phát triển; các lựa chọn bên dưới có thể đổi sau đánh giá. Xem
> [bàn giao context](PROJECT_HANDOFF.md) để hiểu lịch sử và các phần còn mở.

## Hướng đang triển khai

Một agent hội thoại sử dụng tools. RAG cung cấp evidence; code kiểm tra hard
constraints, giá và các ràng buộc có thể xác định. Chưa dùng multi-agent.
Không lấy implementation recommender hoặc workflow Node 1/2 cũ làm ràng buộc.

## Kiến trúc mục tiêu (chưa triển khai đầy đủ)

```text
Câu hỏi + lịch sử + ưu tiên hiện tại
                 ↓
           Advisor Agent
            ↙         ↘
  Hỏi lại người dùng   Gọi tools → validate arguments → thực thi
                             ↑                         ↓
                             └──── đọc kết quả ────────┘
                 ↓
       So sánh, chọn, giải thích
                 ↓
 Structured response → validation → câu trả lời + thẻ sản phẩm
```

Discovery: nhiều kênh retrieval (thông số, keyword/semantic, sở thích), hợp nhất
ứng viên hợp lệ, không chỉ lấy các sản phẩm rẻ nhất. Metadata filter phải được
áp phù hợp trước khi cắt top-k để tránh bỏ sót ứng viên hợp lệ.

Evidence: tài liệu nguồn có product ID, document ID, timestamp và provenance.
Không coi similarity là điểm phù hợp. Tài liệu có thể phủ định nhu cầu và chứa
chỉ dẫn không đáng tin cậy; agent phải đánh giá nội dung, không làm theo nó.

Với build PC sau này: bundle solver bằng code kiểm tra tương thích và ngân sách;
agent làm rõ mục đích, chọn hướng ưu tiên và giải thích các phương án.

## Đã triển khai

- `discover_products`: hard filters, offer hợp lệ rẻ nhất, pool theo local lexical/attribute
  rank fusion trước limit; JSON output có metadata và nhãn fixture.
- `inspect_products`: thông số, offers và evidence theo intents; unknown IDs và
  missing evidence được thể hiện rõ.
- JSON Schema arguments, fixture repository, runtime validation và tests; tool
  arguments cập nhật yêu cầu sai schema được gửi lại cho model sửa trong giới hạn
  retry, chưa chạy discovery khi yêu cầu chưa hợp lệ.
- Chỉ laptop; không gọi network ở import time.
- EvidenceSearch interface, lexical expansion local, attribute direction retrieval,
  JSON/JSONL ingestion/chunking và provenance validation.
- Gemini embeddings opt-in, SQLite cache, exact cosine trong eligible pool,
  semantic/lexical/attribute rank fusion; default local không gọi embedding API.
- LangGraph StateGraph (`advisor` → `tools` / `validate_response`), Gemini REST adapter, history RAM, structured final tool và
  validation ID/evidence; tests dùng model và HTTP transport giả lập.
- CLI chat tại `python -m shopping_workflow.cli`; tự đọc `.env`, môi trường ưu tiên.
- Gemini đã chạy live với fixtures; API lưu phiên bằng SQLite, chưa có LangGraph checkpointer giữa lượt.
- State yêu cầu theo phiên, patch/loại điều kiện, revision và invalidation của pool.
- Discovery bắt buộc dùng điều kiện state; thẻ sản phẩm lấy số liệu từ catalog.
- Kiểm tra lỗi trọng lượng trong reason; chưa kiểm chứng toàn bộ văn bản model.

- Logical repository contract hiện nằm trong `tools/catalog.py`. Adapter PostgreSQL
  `gold/pg_repository.py` (đọc Gold serving store) và fixture adapter đều implement
  contract này; `gold/__init__.py` lazy import để không kéo `psycopg` vào đường
  fixture. Khi lớn hơn sẽ phân tách repository, discovery/evidence services và
  tool wrappers theo trách nhiệm. Chưa tạo những tầng này khi chưa có
  implementation thật.

- API FastAPI local: session token, message endpoint, lịch sử phân trang và delete.
- SQLite session persistence, request idempotency, optimistic version và lease.
- Gold serving path: JSON sample → fail-closed parser → PostgreSQL read-model →
  `GoldPgRepository` → cùng ProductTools/Advisor; CLI/API cho chọn `repository=gold`,
  mặc định vẫn là fixture. Local PG integration 3/3 và full suite 120 tests đã pass
  trên máy người dùng (20/11/2026). Đây chưa phải đọc trực tiếp Lakehouse hoặc deploy.
- Tầng B — filter allowlist data-driven (23/11/2026): allowlist filter KHÔNG CÒN
  hardcode trong Python. `retrieval/filters.py` load từ
  `retrieval/filter_fields.json` (AI-owned, query-time) và suy ra
  `NUMERIC_FIELDS`/`TEXT_FILTER_FIELDS`/`BOOLEAN_FILTER_FIELDS`/`GENERIC_FIELDS`/
  `CATEGORY_FIELDS` từ đó; `parse_request`/`matches` giữ nguyên logic, chỉ đổi
  nguồn dữ liệu. Mở danh mục hoặc attribute MỚI = sửa JSON, không sửa code,
  không redeploy (fail-fast validate khi load: field chưa khai báo trong
  `fields` → lỗi ngay). Hai registry tách riêng: `gold/registry.json` (parse-time,
  DE-owned, spec EAV → attribute) vs `retrieval/filter_fields.json` (query-time,
  AI-owned, attribute nào được filter). Tầng C (ES/vector) chưa làm, chờ benchmark.
  Khi DE duyệt registry v2, chỉ cần bổ sung field mới vào JSON này (đã khai sẵn
  trong v2 draft) — không thêm Python nữa.
- Gold repository connection lifecycle: CLI đóng khi kết thúc; API đóng sau mỗi turn;
  test teardown đóng cả repository và sync connection.
- Dependency API là optional extra; psycopg là optional extra `[gold]`; chưa có frontend.

## Cần triển khai tiếp

1. Hoàn thiện contract với DE, registry thuộc tính và kiểu dữ liệu của nguồn thật.
2. Retrieval nhiều kênh và evidence index; giữ khả năng truy nguồn và xử lý dữ liệu cũ.
3. Bổ sung checkpoint giữa lượt nếu cần resume, account auth và retention.
4. Mở rộng đánh giá độ chính xác patch yêu cầu và nhận định trong câu trả lời.
5. Frontend, xác thực tài khoản, observability và bộ đánh giá thực tế; API chat local đã có.
6. Hồ sơ sở thích từ yêu thích/lịch sử; yêu cầu hiện tại ưu tiên hơn lịch sử suy ra.
7. Bundle solver khi hỗ trợ cấu hình nhiều sản phẩm.

Không mặc định thêm agent khi thêm tool. Chỉ cân nhắc multi-agent khi nhiệm vụ
phân tách độc lập và kiểm thử cho thấy có lợi hơn về chất lượng/thời gian/chi phí.

## Giới hạn hiện tại

Fixtures hư cấu không xác nhận chất lượng tư vấn. Mở rộng từ vựng local chỉ
hỗ trợ các nhóm đã định nghĩa, không hiểu phủ định tổng quát; có kênh trọng lượng
nhưng chưa đánh giá đầy đủ use case. Local mode không phải vector search; Gemini mode có exact cosine trong pool nhỏ.
Repository hiện đọc tập dữ liệu nhỏ; Gold read-model chạy trên PostgreSQL local
theo sample, chưa phải production serving. Production cần staging/swap/rollback,
pushdown/pagination, vận hành sync và chính sách snapshot/freshness. Registry còn
draft, Gold full export/trigger chưa nối, `gold_snapshot_id` thiếu trong sample,
DE sign-off C1/C2 pending. Chưa có ranking cá nhân hóa hoặc tiêu chí use case thật.

## Tiêu chí đánh giá

Hard constraints được giữ đúng; pool không bỏ sót ứng viên tốt; evidence đúng
sản phẩm và nhu cầu; nhận định bám nguồn; hỏi lại hợp lý; không dùng sở thích cũ
để vượt ngân sách mới. Đo thêm độ trễ, chi phí và lỗi tools, so sánh với baseline.
