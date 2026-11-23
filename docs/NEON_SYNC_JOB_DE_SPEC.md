# Gold → Neon sync job — spec cho DE (bản 22/11/2026)

Trạng thái: **đề xuất để DE xác nhận phân công + chốt mục còn mở trong
`docs/DE_REGISTRY_APPROVAL_20261120.md`**. Không thay approval form.

## 1. Luồng tổng thể (1 câu)

Gold publish (Iceberg, Ozone) → **DE export JSON full** → **DE trigger job
sync** (đọc JSON, parse EAV theo registry, full-rebuild 3 bảng catalog +
ghi 1 dòng `sync_run`) → AI/WebUI đọc Neon (PostgreSQL) bằng role read-only.
Gold vẫn là source of truth duy nhất; **không ai ghi ngược lên Gold**.

## 2. Phân công ranh giới

| Việc | Chủ sở hữu | Ghi chú |
|---|---|---|
| Publish Gold (Iceberg) | DE | trigger thủ công hiện tại, không cadence |
| Export JSON full đúng format mẫu, **thêm `gold_snapshot_id` vào meta** | DE | Provenance gap hiện tại: mẫu chỉ có `source_snapshot_id` (Silver) |
| Trigger sync khi `gold_snapshot_id` mới | DE | Không cron, không TTL (Gold chưa có cadence) |
| **Module parse EAV + registry + DDL + logic full-rebuild + reconcile** | AI (repo `ChatbotRecommendation_LakeHouse`) | `src/shopping_workflow/gold/`: `parser.py`, `sync.py`, `registry.json` (v20112026), `pg_schema.sql` |
| Chạy job sync trên infra DE (repo pipeline — code AI và pipeline nằm trên 2 máy khác nhau) | DE | **Job = 5 file tự chứa** (bảng mục 3b): copy sang pipeline làm package `gold_sync`, dependency duy nhất `psycopg` 3.x; KHÔNG cần repo AI, KHÔNG cần langgraph/FastAPI/Gemini |
| Vai trò quyền truy cập Neon, cấu hình kết nối | DE/ops + AI cùng | bảng role ở mục 4 |

Kèm module sync, DE cần: (a) DSN Neon (role `gold_sync`), (b) đường dẫn /
endpoint của file export JSON sau mỗi publish, (c) chạy job + đọc report.

### 3b. Job đồng bộ (trạng thái 23/11: DE copy 5 file, không cần repo AI)

Repo AI và pipeline DE nằm trên 2 máy khác nhau, nên DE nhận job dưới dạng
**5 file copy** từ `src/shopping_workflow/gold/` (đã verify import graph:
`sync.py` chỉ lazy-import `psycopg` khi chạy; `parser.py` thuần stdlib):

| File | Vai trò |
|---|---|
| `sync.py` | `python -m gold_sync.sync <export.json> --dsn <DSN>`; load/build pure + `write_to_pg` atomic + CLI |
| `parser.py` | Parse EAV fail-closed (registry-driven) |
| `registry.json` | Mapping v20112026 (DE đã approve; DE sở hữu bản trong pipeline) |
| `pg_schema.sql` | DDL 4 bảng (DB đã tạo sẵn — để tham chiếu/migration) |
| `__init__.py` | Chạy `python -m gold_sync.sync` được |

### 3b.1. Trình tự DE đặt job vào pipeline (cụ thể, máy của DE)

5 file trên nằm trong repo AI tại `src/shopping_workflow/gold/`. DE nhận
bản tại commit đã push (xem mục "Trạng thái hạ tầng"), copy vào repo
pipeline của DE thành 1 thư mục `gold_sync/` **giữ đúng tên file**:

```
gold_sync/
├── __init__.py     (để `python -m gold_sync.sync` chạy được)
├── sync.py         (job: đọc export JSON → parse → COPY 4 bảng Neon)
├── parser.py       (parser EAV fail-closed, thuần stdlib)
├── registry.json   (mapping v20112026 — DE sở hữu bản này sau khi copy)
└── pg_schema.sql   (DDL tham chiếu; DB Neon đã tạo sẵn, không cần chạy lại)
```

Lưu ý kỹ thuật: `parser.py` tự tìm `registry.json` và `sync.py` tự tìm
`pg_schema.sql` **ở cùng thư mục với chính nó** (qua `__file__`), nên chỉ
cần giữ 5 file trong cùng 1 thư mục, không cấu hình gì thêm. Chạy:

```bash
cd <thư-mục-chứa-gold_sync>
python -m pip install "psycopg[binary]>=3.1,<4"   # 1 lần (Python ≥3.11)
python -m gold_sync.sync <export_gold_full.json> --dsn "<DSN role gold_sync>"
```

Kết thúc in JSON gồm `run_id`, `row_counts`, `parse_report` — chính là
nội dung DE báo lại team AI (mục 4/5). Trong DAG của DE, job là 1 bước
chạy đúng lệnh trên; export JSON là input, DSN là secret của DAG.

Quy tắc ownership: sau khi copy, `registry.json` trong pipeline là **bản
chính do DE quản lý** (approve như hiện tại; bump version khi đổi). Repo AI
giữ mirror cho tests. Lệch version **không im lặng**: mọi attribute +
`sync_run` stamp `registry_version`; reconcile parse report theo mục 4.
ĐIỀU KIỆN CHẠY: Python ≥3.11 (khớp repo AI), `pip install "psycopg[binary]>=3.1"`
(trên máy DE) — KHÔNG cần cài app AI, không cần repo AI.

## 3. DDL và quyền (Neon project `raspy-tree`, branch `production`, DB `gold_serving`)

Neon không cho `CREATE ROLE` trong SQL editor — tạo role qua
**Dashboard → Database credentials → Add role** (mỗi role là một
PostgreSQL role thật, Neon gán quyền theo kiểu role chọn ở đó):

| Role Neon | Kiểu | DB scope | Dùng cho |
|---|---|---|---|
| `gold_sync` | All data | `gold_serving` | Job sync của DE (DDL + INSERT) |
| `ai_readonly` | Read-only | `gold_serving` | `GoldPgRepository` (AI) |
| `webui_app` | Read-only | `gold_serving` | WebUI đọc catalog |

Mật khẩu role tạo qua dashboard; DSN (kèm `sslmode=require`) Neon hiển
thị sẵn theo role + DB. Endpoint: **direct** cho job sync (DDL + 1
transaction), **pooled** cho AI khi API chạy nhiều connection (Neon
Launch có cả hai; hiện CLI/API chỉ 1 connection nên direct cũng được).

DDL: `src/shopping_workflow/gold/pg_schema.sql` (4 bảng
`catalog_product`, `catalog_offer`, `catalog_attribute`, `sync_run`; đã có
`ALTER TABLE ... ADD COLUMN IF NOT EXISTS` cho DB cũ). Chạy 1 lần trong
**SQL editor** (role quản trị `r0`) gắn với DB `gold_serving`. Nếu SELECT
của role read-only bị chặn trên bảng tạo sau (hiếm, vì Neon gán quyền
theo scope DB), chạy thêm trong SQL editor:

```sql
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT ON TABLES TO ai_readonly;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT ON TABLES TO webui_app;
```

- AI (`GoldPgRepository`) dùng DSN role **`ai_readonly`** (`GOLD_PG_DSN` trong `.env`, đã gitignore).
- Job sync của DE dùng role **`gold_sync`**.
- WebUI dùng **`webui_app`** (chỉ đọc catalog; data riêng của WebUI nằm DB khác, không thuộc spec này).

## 4. Nội dung job sync mỗi lần chạy (theo module hiện có)

1. Đọc export JSON full (format mẫu
   `docs/ai_recommendation_laptops_sample_20261120.json` + `gold_snapshot_id`).
2. Parse EAV theo `registry.json` (fail-closed: sentinel/mâu thuẫn/không parse
   được → `value_status` ∈ {missing, ambiguous, unparseable}; **không bịa giá trị**).
3. Trong MỘT transaction: full-rebuild 3 bảng catalog + insert 1 dòng
   `sync_run` (`RETURNING run_id`) với: `gold_snapshot_id`,
   `source_snapshot_id`, `registry_version`, `row_counts`, `parse_report`,
   `finished_at` (UTC). All-or-nothing.
4. **Reconcile sau chạy**: số dòng/hash theo dataset so với Gold (giống cách
   Gold reconcile), KPI tỷ lệ parse fail/ambiguous theo attribute — tỷ lệ
   bất thường là tín hiệu DE xem lại registry, không im lặng.

Vì full-rebuild trong 1 transaction, "promote/rollback" ở quy mô demo =
chạy lại sync từ export JSON trước (bất biến). Staging/swap bằng 2 schema +
atomic rename chỉ cần thêm khi có cadence publish thật (mục 6).

## 5. Các mục DE còn mở (cần chốt trong approval form)

1. **A2** (quản trị sentinel theo source/spec) và **A6** (quy tắc nhiều dòng
   cùng spec) — form hiện chưa tick; parser đang chạy theo hành vi fail-
   closed, chỉ thành "chuẩn hiệu lực" khi DE xác nhận.
2. **Trường ops §1**: cadence publish, đường dẫn/endpoint export JSON,
   retention/expire policy snapshot, người duyệt + ngày.
3. **Thêm `gold_snapshot_id`** vào meta của export JSON (provenance).
4. **§9 SHA-256** file mẫu (C2 đã approve scope demo nhưng hash để trống).
5. (ĐÃ CHỐT 23/11) Job chạy ở pipeline DE dưới dạng 5 file copy (mục 3b):
   `python -m gold_sync.sync <export> --dsn <DSN gold_sync>`; KHÔNG tự viết
   parser/registry riêng.

## 6. Gate trước demo công khai / production

- Registry đã approve (v20112026) cho A1/A3/A4/A5/C1/C2 ✅ — **đủ cho demo
  nội bộ trên Neon**.
- Demo công khai cần: A2 + A6 tick, các trường ops §1 điền, SHA-256 mẫu,
  `gold_snapshot_id` trong export.
- Production thêm: staging/atomic promote/rollback (2 schema hoặc 2 DB +
  swap), đọc AI qua pooler khi có nhiều connection, benchmark P95 trước
  khi loại bỏ đọc Gold trực tiếp.

## Trạng thái hạ tầng (23/11/2026)

- DB `gold_serving` + 4 bảng **đã tạo sẵn trên Neon** (project `raspy-tree`,
  branch `production`), DDL theo `pg_schema.sql` (kèm migration
  `availability_status`).
- `GOLD_PG_DSN` (role `ai_readonly`) **đã vào `.env` repo AI** — AI query
  được ngay khi DE đổ data, không cần code thêm.
- Điều kiện trước khi DE chạy sync: copy 5 file job (mục 3b) + DSN role
  `gold_sync` + Python ≥3.11 + psycopg. **Không cần repo AI.**
- DE chỉ cần: export JSON full (thêm `gold_snapshot_id` vào meta) → chạy
  `python -m gold_sync.sync <export> --dsn <DSN gold_sync>` → báo run_id +
  parse report về AI team.
- **Export lần đầu = dataset laptop** (Gold mẫu hiện có là laptop; file
  JSON mẫu 100 laptop chỉ để test adapter, không phải export full mọi
  danh mục). Multi-category sau này cần: category trong allowlist
  `CATEGORY_FIELDS` (repo AI, hiện laptop + wifi) + registry mapping
  per-category (DE) + dữ liệu — xem mục 5.

## 7. Chạy thử hiện có (trạng thái đã verify)

Trên Neon (Launch), 3 lệnh chứng minh end-to-end:

**Ở máy AI** (repo AI, `.env` đã có `GOLD_PG_DSN`):

```bash
PYTHONPATH=src .venv/bin/python -m shopping_workflow.cli --repository gold --query "..." --json
PYTHONPATH=src .venv/bin/python -m unittest tests.test_gold_pg_integration -v
```

**Ở máy DE** (job 5-file, mục 3b, trên 1 export laptop bất kỳ):

```bash
python -m gold_sync.sync <export.json> --dsn "<DSN gold_sync>"
```
```

Kết quả kỳ vọng (trên sample): 100 product / 100 offer / 1.685 attribute;
parse ok=1.598, ambiguous=3, missing=84, unparseable=0; 59 IN_STOCK /
41 OUT_OF_STOCK; CLI trả `metadata.source=gold_pg`, `is_mock=false`.
