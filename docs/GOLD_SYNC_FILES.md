# Gold Sync Files

## Mục đích

Hai file này tạo thành phần đồng bộ dữ liệu Gold vào **Gold serving store** trên PostgreSQL/Neon để AI recommendation và WebUI có thể truy vấn dữ liệu sản phẩm theo cấu trúc ổn định.

> `sync.py` là code triển khai. `test_gold_sync.py` là test cho code đó; test không đẩy dữ liệu thật lên Neon.

## 1. `src/shopping_workflow/gold/sync.py`

Đây là module sync chính thuộc repo AI. Module thực hiện các bước:

1. Đọc file export Gold dạng JSON.
2. Đọc `meta` và provenance như `gold_snapshot_id`, `source_snapshot_id` và registry version.
3. Chuyển các dataset Gold thành ba nhóm bảng serving:
   - `catalog_product`: sản phẩm và category.
   - `catalog_offer`: offer hiện hành, giá, tồn kho và trạng thái eligible.
   - `catalog_attribute`: thuộc tính đã parse và chuẩn hóa theo registry.
4. Áp dụng nguyên tắc fail-closed:
   - Không tự bịa giá trị khi dữ liệu thiếu hoặc mơ hồ.
   - Ghi nhận `ambiguous`, `missing` và `unparseable` trong `parse_report`.
5. Full-rebuild ba bảng catalog trong một transaction.
6. Ghi một dòng audit vào `sync_run` sau khi load thành công.
7. In báo cáo JSON gồm `run_id`, `row_counts` và `parse_report`.

### Cách load dữ liệu lớn

Module dùng COPY fast path của psycopg 3:

```python
with cur.copy(statement) as copy:
    copy.write(csv_bytes)
```

COPY phải gọi trên **cursor** (`cur.copy()`), không phải connection (`conn.copy()`). Khi dùng fake DB connection hoặc DB-API cursor không hỗ trợ COPY, module vẫn có INSERT fallback để phục vụ test offline.

### Ngoài phạm vi module

Module không crawl website, chạy Spark, đọc trực tiếp Iceberg/Ozone, tạo recommendation, gửi dữ liệu lên Supabase hay tự quyết định registry mapping mới. Nó nhận export Gold đã được tạo trước đó và biến export này thành read model cho AI/WebUI.

## 2. `tests/test_gold_sync.py`

Đây là test suite cho `sync.py`. Test bao phủ:

- Row counts sau khi build load.
- Chọn đúng offer hiện hành.
- Tính `eligible` một cách bảo thủ.
- Parse giá và thuộc tính.
- Xử lý fail-closed khi thiếu hoặc mơ hồ.
- Giữ connection do caller cung cấp, không tự đóng connection.
- COPY fast path dùng cursor context manager.
- INSERT fallback khi cursor không có COPY.
- Round-trip giá trị CSV khó như dấu phẩy, dấu ngoặc kép và PostgreSQL array.

Test dùng fake connection/cursor nên không cần Neon thật. Chạy bằng:

```bash
cd D:/smart-store-ai
PYTHONPATH=src python -m unittest tests.test_gold_sync -v
```

Kết quả gần nhất: **12 test pass, 1 test skip**. Test bị skip là test sample thực tế vì chưa đặt biến môi trường `GOLD_SAMPLE_PATH`; đây không phải lỗi của sync logic.

## Ownership và nơi chạy

- **Repo AI** sở hữu logic parser/registry/sync và test tương ứng.
- **Repo `lakehouse-pipelines`** có bản đóng gói trong `airflow/dags/gold_sync/` để Airflow chạy task `sync_gold_to_neon`.
- Hai bản cần được giữ đồng bộ khi thay đổi contract hoặc API psycopg.
- DSN Neon không được hardcode trong source; Airflow đọc DSN từ Variable `gold_sync_neon_dsn`.

## Lần sync full gần nhất

Lần sync full gần nhất đã commit vào Neon với:

| Trường | Giá trị |
|---|---:|
| `run_id` | 6 |
| `catalog_product` | 26,299 |
| `catalog_offer` | 5,675 |
| `catalog_attribute` | 31,576 |
| `parse_report.ok` | 28,862 |
| `parse_report.ambiguous` | 27 |
| `parse_report.missing` | 2,687 |
| `parse_report.unparseable` | 0 |
| Thời gian full rebuild | 18.3 giây |

Tài liệu này mô tả vai trò của hai file; số liệu sync nên được đối chiếu với bảng `sync_run` và Gold snapshot tương ứng.
