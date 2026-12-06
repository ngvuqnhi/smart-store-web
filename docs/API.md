# API chat và lưu phiên — local MVP

## Khởi động

Cài phần API và dependency kiểm thử:

```bash
.venv/bin/python -m pip install -e '.[api,test]'
PYTHONPATH=src .venv/bin/python -m shopping_workflow.api
```

Mặc định bind `127.0.0.1:8000`, retrieval local. Chat vẫn gọi Gemini qua .env;
health, tạo phiên, lịch sử và tests không cần gọi model.

Chọn Gold PostgreSQL serving repository (cần PG đã sync sample/Gold và extra psycopg):

```bash
.venv/bin/python -m pip install -e '.[api,gold]'
export GOLD_PG_DSN='postgresql://.../gold_serving'
PYTHONPATH=src .venv/bin/python -m shopping_workflow.api \
  --repository gold --gold-dsn "$GOLD_PG_DSN" \
  --session-store postgres --session-database-url "$SESSION_DATABASE_URL"
```

Dev trên macOS nếu psycopg báo thiếu `libpq`, cài binary wheel trong cùng `.venv`:
`.venv/bin/python -m pip install 'psycopg[binary]>=3.1,<4'`. API tạo Advisor theo mỗi lượt
và đóng Gold connection ở `finally`; CLI cũng đóng connection khi query xong/thoát. Fixture
là mặc định và không cần PostgreSQL. Có thể kết hợp retrieval và CORS:

```bash
PYTHONPATH=src .venv/bin/python -m shopping_workflow.api \\
  --repository gold --gold-dsn "$GOLD_PG_DSN" \\
  --retrieval gemini --cors-origin http://localhost:3000
```

OpenAPI/Swagger: `http://127.0.0.1:8000/docs`. Health: `GET /health`.
Không tạo model, đọc key hoặc gọi mạng ở import time. Không tự chạy server khi import.

## Endpoints

| Method | Path | Mục đích |
|---|---|---|
| GET | `/health` | Liveness; không xác nhận key/quota Gemini hoạt động |
| POST | `/sessions` | Tạo phiên, nhận token một lần |
| GET | `/sessions/{id}` | State công khai + lịch sử phân trang |
| POST | `/sessions/{id}/messages` | Gửi một lượt tư vấn |
| DELETE | `/sessions/{id}` | Xoá phiên và các lượt đã lưu |

Các endpoint có `{id}` cần `Authorization: Bearer <session_token>`.
Token là quyền truy cập phiên ẩn danh, chưa liên kết tài khoản người dùng. Không
truyền Gemini API key từ frontend. Token được hash trong SQLite, không trả lại qua
history. Mất token thì chưa có cơ chế khôi phục; tạo phiên mới.

## 1. Tạo phiên

```bash
curl -X POST http://127.0.0.1:8000/sessions
```

Response 201:

```json
{
  "session_id": "<UUID>",
  "session_token": "<TOKEN_CHỈ_TRẢ_MỘT_LẦN>",
  "version": 0
}
```

## 2. Gửi tin nhắn

```http
POST /sessions/<UUID>/messages
Authorization: Bearer <SESSION_TOKEN>
Content-Type: application/json
```

```json
{
  "request_id": "7ae375d8-e6c3-4a67-8ff4-a30520952d58",
  "expected_version": 0,
  "query": "Laptop dưới 20 triệu, RAM ít nhất 16 GB, ưu tiên nhẹ"
}
```

- `request_id`: UUID do client tạo cho một lần gửi logic. Retry cùng text dùng
  lại UUID này; không tạo UUID mới mỗi lần thử lại vì có thể gọi model lần nữa.
- `expected_version`: version từ lần tạo phiên, response hoặc GET gần nhất.
- `query`: 1–8.000 ký tự sau khi strip khoảng trắng đầu/cuối; không nhận trường lạ.

Response 200:

```json
{
  "request_id": "7ae375d8-e6c3-4a67-8ff4-a30520952d58",
  "version": 1,
  "response": {
    "status": "clarification_needed",
    "answer": "Bạn dự kiến ngân sách bao nhiêu?",
    "selected_products": [],
    "product_cards": [],
    "requirements": {},
    "metadata": {}
  }
}
```

Ví dụ trên là câu hỏi làm rõ. Với recommended phải có selected
products hợp lệ; product_cards chứa giá/offer/thông số từ catalog. Frontend hiển
thị answer, cards, reasons và limitations theo contract hiện hành.

Lượt sau đổi ngân sách dùng expected_version=1 và request_id mới. State yêu cầu
được nạp từ SQLite trước khi chạy graph; model tiếp tục nhận lịch sử Gemini cũ.

## 3. Đọc lịch sử

```http
GET /sessions/<UUID>?after=0&limit=50
Authorization: Bearer <SESSION_TOKEN>
```

Response có session_id, version, requirements, busy, turns, has_more, next_after.
Mỗi turn có id, request_id, query, result và created_at (Unix seconds).
`after` là cursor ID của turn; dùng next_after cho trang sau, limit tối đa 100.
Không trả raw tool messages, thought signatures hoặc API credentials cho frontend.

## Retry, lỗi và đồng thời

| HTTP | Ý nghĩa | Hành động client |
|---|---|---|
| 401/403 | Thiếu bearer token | Bổ sung token phiên |
| 404 | Không có phiên hoặc token sai | Kiểm tra phiên/token; không lộ sự tồn tại phiên khác |
| 409 | Đang xử lý, version cũ hoặc request_id dùng cho text khác | Đọc lại state/history, tránh gửi đúp |
| 422 | Body/path/query sai kiểu hoặc giới hạn | Sửa request |
| 502 | Agent lỗi/vượt giới hạn | Kết quả lỗi đã lưu, cùng request_id trả lại lỗi đó |
| 503 | Chưa cấu hình model hoặc lỗi chưa commit | Có thể retry cùng request_id sau khi khắc phục |

Khi trả lỗi agent có metadata.error_code: lưu kết quả lỗi và tăng version, nhưng
không commit messages/requirements bị thay đổi trong lượt thất bại. Muốn chạy
model lại sau kết quả 502 phải dùng request_id mới và version mới.

Cùng request_id và cùng query đã hoàn tất trả đúng envelope cũ, kể cả expected_version
cũ, không gọi model. Nếu đã có lượt mới hơn, version trong response replay vẫn là
version lịch sử của request đó; frontend không hạ version hiện tại, nên GET lại khi cần.

Mỗi phiên chỉ có một lượt in-flight. SQLite lease mặc định 20 phút để worker chết
không khoá phiên mãi; lease cũ không commit được sau khi bị thay thế. Bình thường
không có DB lock trong lúc gọi model. Idempotency đảm bảo không gọi lại request đã
commit; nếu process chết sau khi gọi API nhưng trước commit, retry có thể phát sinh
API call mới. Không hứa exactly-once cho dịch vụ ngoài.

## Lưu trữ và phạm vi

- SQLite mặc định `.cache/shopping/sessions.sqlite3` (Git ignore), phù hợp local/offline.
- Khi deploy Render/Neon, dùng `SESSION_STORE=postgres` và `SESSION_DATABASE_URL` trỏ tới database application riêng (ví dụ `shopping_advisor_app`), không dùng `GOLD_PG_DSN`.
- Schema PostgreSQL nằm ở `src/shopping_workflow/api/session_schema.sql`; `PostgresSessionStore` cũng tự khởi tạo bằng `CREATE TABLE IF NOT EXISTS`.
- Gold serving database và session database là hai storage boundary độc lập: Gold do DE sync, session do API ghi.
- `SESSION_DATABASE_PATH` có thể dùng để override đường dẫn SQLite local.

*Note: schema SQLite vẫn giữ nguyên cho test/offline; API contract không đổi khi chuyển storage.*

Environments:

```env
SESSION_STORE=postgres
SESSION_DATABASE_URL=postgresql://.../shopping_advisor_app?sslmode=require
GOLD_PG_DSN=postgresql://.../<gold-database>?sslmode=require
```

Không commit connection string hoặc credentials.

- Lưu history hiển thị, raw Gemini context, requirements và version. Restart cùng
  đường dẫn DB vẫn tiếp tục phiên nếu client giữ token.
- Đây là application-level session persistence, không phải LangGraph checkpointer
  hoặc resume giữa một lượt đang chạy. Graph chạy lại từ đầu lượt sau sự cố.
- DELETE xoá logic phiên/turns và bị chặn khi đang xử lý. Chưa có TTL, account auth,
  retention policy, mã hóa at-rest hoặc bảo đảm xoá vật lý mọi byte SQLite.
- Mặc định localhost, một worker. Chưa có rate limits, production gateway, streaming,
  request body byte limit ở proxy hoặc bảo vệ tạo phiên công khai cho deployment Internet.
- Chưa có frontend; API/OpenAPI sẵn sàng để frontend tích hợp.

Tham khảo: [FastAPI lifespan](https://fastapi.tiangolo.com/advanced/events/),
[FastAPI testing](https://fastapi.tiangolo.com/tutorial/testing/).
