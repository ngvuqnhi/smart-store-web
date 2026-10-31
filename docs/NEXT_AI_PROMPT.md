# Prompt mở đầu cho AI tiếp theo

Copy phần bên dưới và gửi kèm repo working tree hiện tại hoặc các file được nhắc đến. Không gửi `.env`, `.cache` hay session database.

---

Bạn đang tiếp tục project **ChatbotRecommendation_LakeHouse / Shopping Advisor Agent** của mình. Hãy trao đổi bằng tiếng Việt, giải thích rõ mục đích và luồng chạy khi cần.

**Cách làm việc:** project vừa triển khai vừa phát triển; chưa chốt toàn bộ kiến trúc, công nghệ, schema hay roadmap. Được đề xuất điều chỉnh nếu có lý do và cách kiểm chứng. Đừng cố giữ code cũ chỉ vì đã tồn tại, cũng đừng viết lại toàn bộ khi chưa hiểu trạng thái. Phân biệt điều đã chạy, smoke test, ý tưởng và phần chưa làm.

**Mục tiêu:** AI tư vấn sản phẩm CNTT, hiểu nhu cầu qua hội thoại, chủ động tra cứu, đưa nhiều phương án/đánh đổi và tiến tới cá nhân hóa. Bản chạy được hiện chỉ hỗ trợ laptop, dùng 6 sản phẩm và 12 tài liệu hoàn toàn hư cấu. Chưa kết nối Lakehouse, chưa có frontend hoặc tích hợp Java thật.

**Implementation hiện tại:** Python `src/shopping_workflow`, một agent LangGraph (`advisor`, `tools`, `validate_response`), Gemini REST tool calling; `update_requirements`, `discover_products`, `inspect_products`, `finish_response`; yêu cầu nhiều lượt, cards từ catalog; retrieval local lexical/attribute RRF và Gemini embeddings opt-in có SQLite cache; evidence JSON/JSONL ingestion; chat CLI; FastAPI + SQLite session persistence, token, idempotency, version/lease. CLI history ở RAM; API lưu sau lượt, chưa checkpoint giữa node. 77 tests offline pass ngày 31/10/2026.

**Lịch sử cần tránh nhầm:** từng có `smart_store_ai` với weighted hybrid ranker 70/30 và workflow Node 1/2. Chúng đã bị loại khỏi working tree khi chuyển sang agent/tools/evidence. Đừng coi tài liệu hoặc HEAD cũ là implementation hiện hành. Nhiều thay đổi mới chưa commit; clone remote có thể thiếu bản hiện tại.

**Nguyên tắc tư vấn:** code giữ hard constraints và không tự nới; soft intents không tự thành filter cứng. Yêu cầu hiện tại ưu tiên hơn lịch sử suy ra. Score retrieval là độ liên quan, không phải mức phù hợp cá nhân. Giá/thông số lấy từ catalog/cards; evidence đúng sản phẩm và nguồn. Thiếu evidence không có nghĩa sản phẩm không phù hợp; tài liệu liên quan có thể phủ định. RAG phục vụ cả mô tả/chi tiết/review, không chỉ nhu cầu mềm. Review crawl dạng text sạch dùng được, không bắt buộc PDF/HTML. Không trộn tài liệu thật với fixture catalog.

**Còn mở/chưa triển khai:** contract DE và catalog thật, benchmark chất lượng/groundedness/patch correctness, xử lý review trái chiều có hệ thống, frontend, Java/BFF integration, production auth/observability, vector DB, personalization/CF, nhiều category, bundle solver, multi-agent. Các mục này không phải danh sách bắt buộc phải xây ngay. Cần chọn bước tiếp theo theo mục tiêu hiện tại và dữ liệu sẵn có.

Hãy đọc theo thứ tự:
1. `docs/PROJECT_HANDOFF.md` — context đầy đủ, lịch sử, quyết định mở, giới hạn, lệnh chạy.
2. `README.md`, `docs/ARCHITECTURE.md`, `docs/RETRIEVAL.md`, `docs/API.md`, `docs/TESTING.md`.
3. Git status/diff, source và tests liên quan trước khi sửa. Giữ các thay đổi đang có của mình.

Sau khi đọc, tóm tắt ngắn bạn hiểu gì, nêu khoảng trống quan trọng và đề xuất bước tiếp theo cùng cách kiểm chứng. Đừng khẳng định production-ready hoặc hiểu đúng mọi nhu cầu chỉ vì tests pass. Không đọc/in secrets để tổng hợp context và không tự gọi API có phí chỉ để kiểm tra tài liệu.
