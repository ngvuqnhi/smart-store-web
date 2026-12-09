# Category readiness và registry kế thừa

## Mục tiêu

AI có một generic agent/tool engine cho nhiều category. Category metadata không được nhân bản thành một file/workflow riêng cho từng danh mục. Registry query-time dùng kế thừa:

```text
universal → domain profile → category override
```

Gold `category_code`, product, offer và parsed attributes vẫn là source of truth. Registry không tạo dữ liệu thiếu và không biến category có product nhưng không có offer thành category bán được.

## Các file

```text
src/shopping_workflow/retrieval/category_registry.json
```

Chứa profile/domain/category override, aliases, comparison fields và intent signals.

```text
src/shopping_workflow/retrieval/registry.py
```

Resolve inheritance và fail-closed khi category không có trong Gold.

```text
src/shopping_workflow/retrieval/filter_fields.json
```

Vẫn giữ type declaration/legacy compatibility. Category đã có trong registry mới lấy fields từ registry kế thừa; category khác tiếp tục fallback allowlist cũ hoặc generic.

```text
scripts/category_readiness_report.py
```

Sinh readiness report từ Gold serving database, không đọc secrets ra output.

## Readiness semantics

```text
blocked_no_in_stock_offers
```

Có product record nhưng chưa có offer hợp lệ còn hàng. Đây là trạng thái dữ liệu/thương mại, không phải kết luận sản phẩm không phù hợp.

```text
generic_only
```

Có offer nhưng chưa có attribute đủ để dùng capability chuyên biệt; chỉ nên tư vấn generic ở mức giá/brand và phải nói rõ giới hạn.

```text
needs_mapping
```

Có offer và attributes nhưng cần review mapping/filter/comparison trước khi gọi là category-ready.

Readiness report không tự động đánh dấu production-ready. DE bổ sung/correct ETL hoặc crawl sẽ làm counts/coverage thay đổi; chạy lại report và review registry là đủ.

## Sinh report

```bash
.venv/bin/python -m pip install -e '.[gold]'
GOLD_PG_DSN='postgresql://.../<gold-database>?sslmode=require' \
  PYTHONPATH=src .venv/bin/python scripts/category_readiness_report.py \
  > category_readiness.json
```

Không commit DSN hoặc report chứa dữ liệu nhạy cảm nếu chưa được phép.

## Intent signals

Intent signal là soft ranking signal, không phải hard filter. Mỗi signal có field và direction:

```json
{
  "portability": [
    {"field": "weight_kg", "direction": "lower_is_better"}
  ]
}
```

Nếu field không có trong product/category data, signal bị bỏ qua hoặc giữ unknown; không tự bịa giá trị, không loại sản phẩm chỉ vì thiếu field. Hard filters tiếp tục đi qua `filter_fields.json`/registry và fail-closed.

## Dữ liệu thiếu do ETL/crawl

Không thêm fallback giả để làm category có vẻ hoàn chỉnh. Các trường như camera resolution, monitor refresh rate hoặc RAM offer phải đến từ Gold sync/ETL và được ghi nhận provenance. Khi DE sửa dữ liệu, AI chỉ cần:

```text
1. sync lại Gold serving DB;
2. chạy readiness report;
3. cập nhật category registry nếu field đã được contract xác nhận;
4. chạy contract/smoke tests.
```

Không dùng normalized features trong Gold ở giai đoạn này. Không để LLM tự biến text thành hard numeric filter.
