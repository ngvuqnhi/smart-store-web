# Retrieval local và pipeline evidence

## Phạm vi

Chưa có tài liệu thật: giữ 6 laptop và 12 tài liệu hư cấu. Đã có provider Gemini embeddings opt-in; mặc định local không gọi mạng.
Interface cho phép thay provider mà không đổi tools của agent.

Local retrieval hiện dùng:

1. Hard filters trên catalog/offers trước khi giới hạn pool.
2. Chuẩn hóa chữ có/không dấu, mở rộng một số nhóm từ Việt–Anh.
3. Xếp hạng đoạn tài liệu liên quan cho từng intent.
4. Với ưu tiên nhẹ/di chuyển, thêm kênh xếp theo trọng lượng thực tăng dần.
5. Hợp nhất các rank bằng RRF; các giá trị ngang nhau cùng rank, sau đó phá hòa
   bằng giá và ID. Sản phẩm không có tín hiệu vẫn được giữ trước final limit.

`retrieval_signals` giải thích kênh/rank, không phải evidence hay kết luận phù hợp.
`policy_version=hybrid-discovery-v2`. Đây là chính sách ban đầu cần benchmark:
intent portability hiện có cả text và attribute channel nên có thể nhận nhiều
đóng góp hơn intent chỉ có text; chưa áp trọng số ưu tiên do người dùng khai báo.
Không gọi đây là learned semantic search, BM25 hoặc cá nhân hóa.

Ví dụ `battery` có thể tìm đoạn "Chưa có kiểm thử pin". Câu phủ định vẫn liên quan;
agent phải đọc và đánh giá. Ngoài các cụm phủ định được nhận biết để tắt kênh
weight, chưa có khả năng hiểu phủ định tổng quát hoặc phân tích tác vụ chuyên sâu.

## Contract tài liệu

JSON array, object có `documents` array, hoặc JSONL mỗi dòng một document:

```json
{
  "document_id": "fixture-laptop-code-review",
  "product_id": "fixture-laptop-code",
  "text": "[FICTIONAL FIXTURE] Nội dung mẫu để thử nghiệm.",
  "document_type": "user_review",
  "source_url": null,
  "observed_at": "2026-10-23T00:00:00+00:00",
  "is_mock": true
}
```

Product ID phải thuộc catalog, ID tài liệu không trùng, timestamp có timezone.
Real documents yêu cầu URL http(s), is_mock=false và catalog thật tương ứng.
Không gắn tài liệu thật với sản phẩm fixture hoặc ngược lại. URL đúng định dạng
chưa chứng minh nguồn đáng tin hoặc nội dung đúng; pipeline không tự crawl URL.

## Chuẩn bị passage export

```bash
PYTHONPATH=src .venv/bin/python -m shopping_workflow.evidence \
  --input src/shopping_workflow/fixtures/catalog.json \
  --catalog src/shopping_workflow/fixtures/catalog.json \
  --output /tmp/shopping-evidence.jsonl
```

Chia đoạn theo ký tự (mặc định 1.200, overlap 150), không phải token/model-aware.
Giữ parent ID, nguồn, timestamp, offsets và content hash; ID chunk thay đổi khi
nội dung thay đổi. Validate toàn bộ trước khi ghi atomic để không phá export cũ.
Chưa xử lý PDF/HTML trực tiếp; cần chuẩn hóa các nguồn đó thành document records.

## Dùng export với tools/agent

```bash
PYTHONPATH=src .venv/bin/python -m shopping_workflow.tools inspect_products \
  --evidence-file /tmp/shopping-evidence.jsonl \
  --input '{"product_ids":["fixture-laptop-code"],"intents":["battery"]}'

PYTHONPATH=src .venv/bin/python -m shopping_workflow.cli \
  --evidence-file /tmp/shopping-evidence.jsonl
```

EvidenceSearch chỉ được trả passages đúng product/intent, giữ nguyên text và
provenance, score hữu hạn [0,1], đúng giới hạn hit. Tool kiểm tra lại output provider.
Nếu lỗi, tool giữ catalog details, xoá evidence và thêm cảnh báo. Không tự thay
bằng mock. metadata.status của catalog và evidence_status là hai trạng thái khác nhau.

## Thiết kế embeddings và lựa chọn còn mở

Provider Gemini embeddings đã triển khai (xem phần dưới). Sentence Transformers
local là phương án có thể thử sau, chưa triển khai.
Cần embed documents một lần, cache theo nội dung + model + version + task, query
riêng theo mỗi intent, giữ cùng không gian vector và lọc product IDs trước top-k.
Khi đổi model phải tạo lại index; không trộn vector khác model/dimension.

Không download model local hoặc cài torch. Gemini API chỉ gọi khi chọn provider gemini.
Với provider embeddings, cần đối chiếu recall/ranking, latency và chi phí với baseline
local trên bộ câu hỏi độc lập, không chỉ các fixture được thiết kế sẵn.

## Gemini embeddings đã triển khai

Chọn rõ provider khi chạy; mặc định vẫn là local để không vô tình gọi API:

```bash
PYTHONPATH=src .venv/bin/python -m shopping_workflow.tools discover_products \
  --retrieval gemini \
  --input '{"category":"laptop","hard_constraints":{"max_price_vnd":20000000,"min_ram_gb":16},"soft_intents":["nhẹ để đi học","thời lượng sử dụng không cắm sạc"]}'

PYTHONPATH=src .venv/bin/python -m shopping_workflow.tools inspect_products \
  --retrieval gemini \
  --input '{"product_ids":["fixture-laptop-code"],"intents":["thời lượng sử dụng không cắm sạc"]}'

PYTHONPATH=src .venv/bin/python -m shopping_workflow.cli --retrieval gemini
```

Dùng GEMINI_API_KEY từ .env; GEMINI_EMBEDDING_MODEL là cấu hình riêng, mặc định
`gemini-embedding-001`, không dùng GEMINI_MODEL (chat). Mỗi văn bản gửi đến API
là passages hoặc query theo lựa chọn provider. Có thể phát sinh phí embedding.

Implementation:

- REST batchEmbedContents, tối đa 100 texts/request, timeout 30 giây.
- Task RETRIEVAL_DOCUMENT và RETRIEVAL_QUERY tách biệt, vector 768 chiều và chuẩn hóa L2.
- Cache SQLite tại `.cache/shopping/embeddings.sqlite3` (Git ignore). Cache key hash
  của nội dung, model, dimensions, task và phiên bản adapter; không lưu API key/text.
- Có thể đổi đường dẫn bằng `--embedding-cache`. Không tự xoá cache giữa các lượt.
- Validate số vector, số chiều, giá trị finite và norm khác 0 trước khi lưu cache.
- Exact cosine search trong pool nhỏ, lọc product IDs trước khi embed và top-k.
- Inspection giữ provenance nguyên vẹn; similarity là độ liên quan, không phải
  xác suất hoặc chứng minh sản phẩm đáp ứng nhu cầu.
- Ngưỡng cosine mặc định 0.3 là điểm khởi đầu chưa calibration; chỉnh qua constructor
  `GeminiEvidenceSearch(embeddings, min_similarity=...)` và benchmark trước production.
- Discovery hợp nhất semantic, lexical và attribute ranks bằng RRF. Khi API lỗi,
  giữ local discovery, metadata.semantic_status=unavailable và cảnh báo rõ.
  Inspection khi API lỗi trả details không evidence cùng evidence_status=unavailable.

Smoke test thật đã tìm review pin cho query "thời lượng sử dụng không cắm sạc".
Đoạn "Chưa có kiểm thử pin" vẫn có cosine cao và phải được hiểu là thiếu bằng chứng,
không phải pin tốt. Lặp inspection dùng cache, không tăng API request count.

Chưa có vector database/ANN, cache TTL, quota management, API retry hoặc benchmark
chất lượng trên dữ liệu thật. Không coi sample nhỏ này là đo độ chính xác tổng quát.

Tài liệu API: [Gemini embeddings](https://ai.google.dev/api/embeddings).
