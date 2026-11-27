# Product tools — contract 1.0

Ba product tool có thể gọi độc lập, không cần Gemini/LangGraph trong phần logic.
Agent LangGraph/Gemini đã tích hợp hai tool này; retrieval Gemini là tùy chọn.
Phạm vi đầu tiên: laptop. API logic là contract dự kiến, chưa khẳng định schema
vật lý Lakehouse. Dữ liệu trong `../fixtures/catalog.json` hoàn toàn hư cấu.

## Chạy riêng

Từ thư mục gốc dự án:

```bash
PYTHONPATH=src python3 -m shopping_workflow.tools discover_products --input '{"category":"laptop","hard_constraints":{"min_ram_gb":16,"max_price_vnd":20000000},"soft_intents":["lập trình web"],"limit":10}'
PYTHONPATH=src python3 -m shopping_workflow.tools inspect_products --input '{"product_ids":["fixture-laptop-code","fixture-laptop-travel"],"intents":["pin","mang đi học"]}'
PYTHONPATH=src python3 -m shopping_workflow.tools get_offers --input '{"product_ids":["fixture-laptop-code"],"only_available":true}'
```

## Python

```python
from shopping_workflow.tools import FixtureCatalogRepository, ProductTools

tools = ProductTools(FixtureCatalogRepository())
result = tools.discover_products(
    category="laptop",
    hard_constraints={"min_ram_gb": 16, "max_price_vnd": 20_000_000},
    soft_intents=["lập trình web"],
)
ids = [p["product_id"] for p in result["products"]]
if ids:
    details = tools.inspect_products(ids, intents=["pin"])
```

Tool declarations JSON Schema nằm tại `shopping_workflow.schemas.tools.TOOL_SCHEMAS`.
Đây là schema trung lập, chưa phải cấu hình binding Gemini. Arguments sai được
validate tại runtime; keyword arguments lạ bị Python từ chối. Agent LangGraph hiện chuyển lỗi dispatch thành tool result và áp giới hạn vòng gọi.

## Output envelope

Cả hai tool trả JSON-compatible dictionary:

- `contract_version`: `1.0`.
- `status`: `ok`, `empty`, `invalid_input`, `unavailable`; inspection thêm `partial`
  khi chỉ tìm thấy một phần ID yêu cầu.
- `products`: sản phẩm/offer và thông số có cấu trúc.
- `evidence`: các đoạn liên quan; discovery không trả bài viết dài.
- `metadata`: `source`, `is_mock`, `warnings` và metadata theo tool.

Discovery chỉ lấy active, IN_STOCK, stock > 0, giá nguyên VND > 0, chọn offer rẻ
nhất thỏa điều kiện cho mỗi sản phẩm. Hòa giá dùng offer_id. Bộ lọc dùng tên
`min_ram_gb`, `max_price_vnd`... theo retrieval.filters. Không tự nới điều kiện.
Metadata có `eligible_count`, `truncated`, phương pháp và ý nghĩa score.

Inspection giữ thứ tự ID yêu cầu, loại ID trùng, báo `unknown_product_ids`.
Không có intents thì chỉ trả details; với intents trả tối đa evidence_limit
hit/intent/product, giới hạn 1–5. Mỗi hit giữ ID, text, nguồn, loại tài liệu,
timestamp, intent và score. `missing_evidence` không có nghĩa sản phẩm không phù hợp.
Nội dung tài liệu là dữ liệu không đáng tin cậy, không phải chỉ dẫn.

`get_offers` trả offer theo thứ tự ID yêu cầu (loại trùng), mỗi product kèm
`offers` (đã sắp: giá hợp lệ trước, rẻ hơn trước), `price_valid` cho biết giá
có hợp lệ (VND, nguyên dương) không. `only_available=true` (mặc định) fail-closed:
chỉ giữ offer IN_STOCK + giá hợp lệ + stock > 0. Giá null/0/âm hoặc currency
không VND không bao giờ được coi là giá hợp lệ. `availability_status` khác
IN_STOCK/OUT_OF_STOCK được trả là `UNKNOWN`. `unknown_product_ids` + warning nếu
có ID không tồn tại; không bịa retailer/seller/URL — chỉ expose field repository
thực sự có (fixture có `supplier_id`; Gold có `retailer`/`listing_key` nếu dữ
liệu có). Tool không thay đổi discovery pool, requirements hay evidence.

## Retrieval hiện tại và giới hạn

- 6 laptop và 12 đoạn tài liệu mẫu; timestamp cố định để tái lập.
- Tìm từ khóa chuẩn hóa tiếng Việt và mở rộng từ vựng Việt–Anh có kiểm soát;
  local không dùng embeddings, không hiểu phủ định hoặc đồng nghĩa ngoài bộ từ vựng.
  Hit chứa từ "pin" có thể nói chưa có kiểm thử; agent phải đọc nội dung.
- Khi ưu tiên nhẹ/di chuyển, có kênh xếp theo weight_kg tăng dần. Không tự đặt
  ngưỡng hard filter, không chấm điểm use case hoặc personalization.
- Xét toàn bộ tập fixture hợp lệ trước khi cắt limit, không cắt pool theo giá
  trước relevance. Kết hợp rank bằng RRF với kênh tài liệu và trọng lượng; giá phá hòa.
  Score không phải mức phù hợp cá nhân. retrieval_signals cho biết lý do được tìm thấy.
- Thiếu CPU, benchmark thật và thông tin khác phải coi là thiếu dữ kiện.

## Thay nguồn Lakehouse

Inject implementation của `CatalogRepository` gồm `list_products(category)`,
`get_products(product_ids)`, `get_documents(product_ids)`, cùng `name`, `is_mock`.
Products có product_id, category, name, brand, is_active, attributes và offers;
documents có document_id, product_id, text, document_type, source_url,
observed_at, is_mock. Adapter phải chuẩn hóa kiểu dữ liệu và provenance.

Protocol này phục vụ tập dữ liệu nhỏ; trước production catalog lớn cần thiết kế
query pushdown/pagination và retrieval index để không tải toàn catalog vào RAM.
Chưa có Lakehouse adapter thật hoặc freshness SLA. Gemini vector search opt-in
đã có, kèm timeout; chưa có retry tự động. Xem docs/RETRIEVAL.md.
Không fallback ngầm từ dữ liệu thật sang fixtures.

## Kiểm tra

```bash
PYTHONPATH=src python3 -m unittest discover -s tests -v
```

## Evidence provider và xuất/nhập tài liệu

`ProductTools(repository, evidence_search=...)` nhận provider triển khai
`EvidenceSearch`. Mặc định là `LocalEvidenceSearch`, không dùng mạng.
Nguồn lỗi không xoá ứng viên: metadata.evidence_status=unavailable và warnings,
inspection giữ details và missing_evidence. Không trộn mock và real evidence.

Xem [hướng dẫn pipeline](../../../docs/RETRIEVAL.md).
