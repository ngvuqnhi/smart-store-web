# Kiểm tra triển khai

Kiểm tra offline lại: **2026-10-31**, 77 tests pass, không skip, không gọi mạng.
Các smoke tests live bên dưới là ghi nhận trước đây (2026-10-30), không chạy lại
trong lần rà soát bàn giao. Phạm vi: fixtures, một agent LangGraph, Gemini tool calling.

## Kiểm tra tự động

```bash
PYTHONPATH=src .venv/bin/python -m unittest discover -s tests -v
```

77 tests pass khi cài extras api,test. Nếu chưa cài FastAPI, HTTP tests được skip. Không gửi network trong suite. Bao phủ:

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
