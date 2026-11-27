# Agent Business Tool Contract (Draft v1)

Trạng thái: draft để làm baseline refactor; chưa thay thế contract DE/Gold.

## Quy ước chung

Mọi tool trả `contract_version`, `status`, `metadata.source`, `metadata.is_mock`, `metadata.warnings`. Trạng thái dùng: `ok`, `empty`, `partial`, `invalid_input`, `unavailable`.

Không tool nào được trả dữ liệu do model tự bịa. Tool phải giữ product/document IDs và thời điểm/snapshot nếu nguồn có.

## Tools

### `update_requirements`

Mục đích: patch requirements hiện tại của phiên. Bắt buộc trước product tools trong lượt hiện tại.

Input chính: `category`, `hard_constraints`, `remove_hard_constraints`, `soft_intents`.

Output: requirements canonical, revision và warnings. `{}` có nghĩa giữ nguyên nếu contract hiện tại cho phép.

Guardrails: hard constraints fail-closed; soft intents không thành filter cứng; thay đổi requirements làm vô hiệu pool/comparison/evidence cũ.

### `search_products`

Tên implementation hiện tại: `discover_products`.

Mục đích: tạo candidate pool sản phẩm đang active, có offer hợp lệ, thỏa hard constraints và được xếp theo retrieval relevance.

Input: `category`, `hard_constraints`, `soft_intents`, `limit`.

Output tối thiểu: product ID/name/category/brand, attributes, đại diện offer hợp lệ, `eligible_count`, retrieval metadata, snapshot/observed time nếu có, warnings.

Không phải output cuối cùng và retrieval score không phải suitability score.

### `get_product_details`

Tên implementation hiện tại: `inspect_products`.

Mục đích: đọc catalog facts của product IDs và tùy chọn tìm evidence theo topics.

Input: `product_ids`, `topics/intents`, `evidence_limit`.

Output: products/facts, evidence, missing evidence, unknown IDs, provenance và warnings.

### `compare_products`

Mục đích: so sánh 2–3 sản phẩm cùng category theo fields tương ứng.

Input: `product_ids`, optional `fields`.

Output: comparison table, fields, values, unknown fields, provenance.

Không tự chấm suitability và không tự tạo kết luận ngoài dữ liệu.

### `get_offers`

Mục đích: đọc các offer của product, gồm giá, retailer, stock, availability, URL và observed time.

Input dự kiến: `product_ids`, `only_available`, optional `limit_per_product`.

Phải phân biệt `IN_STOCK`, `OUT_OF_STOCK`, `UNKNOWN`; giá thiếu/invalid không được coi là giá hợp lệ. Nếu source chưa có retailer/URL thì trả unknown, không suy diễn nơi mua.

### `search_product_documents`

Tên implementation hiện tại có thể dùng evidence search.

Mục đích: tìm manual/spec/review/warranty theo product và topic.

Input: `product_ids`, `topics`, optional `document_types`, `limit`.

Output: text chunk, product/document ID, type, source URL, observed time, content hash, retrieval score và warnings.

Quarantined/unverified documents không được retrieve. Review phải được trình bày như claim của nguồn.

## Luồng mẫu

- Recommendation: `update_requirements -> search_products -> get_product_details/compare_products -> deliberation -> fact-check -> finish_response`.
- Giá/stock: `update_requirements -> search_products nếu cần -> get_offers -> finish_response`.
- Manual/review: xác định product -> `search_product_documents` -> fact-check provenance -> finish_response.

## Quy tắc fact-check

Fact-check phải kiểm tra candidate ownership, hard constraints, product/field/value, offer/freshness và evidence ownership trước khi trả lời. Claim không kiểm chứng được phải chuyển thành unknown/warning hoặc loại bỏ.
