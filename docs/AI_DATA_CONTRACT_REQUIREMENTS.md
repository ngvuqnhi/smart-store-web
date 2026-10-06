# AI Data Contract Requirements

Trạng thái: **đề xuất để chốt với Data Engineering**. Tài liệu này mô tả dữ liệu logic mà AI Recommendation System cần; tên bảng, cột vật lý, storage engine và cách DE tạo Gold layer có thể khác miễn là dữ liệu cung cấp được ánh xạ đầy đủ.

## 1. Mục tiêu và phạm vi MVP

MVP là Hybrid Recommender cold-start cho laptop:

```text
candidate generation → hard filtering → content-based score + business/data score → explainable Top-K
```

Collaborative Filtering (CF), RAG và LLM intent extraction chưa phải dependency của MVP. Tuy vậy, phần 6–7 nêu dữ liệu nên thu thập sớm để có thể mở rộng sau.

## 2. Quy ước chung

- `product_id`, `offer_id`, `supplier_id` là định danh ổn định, không tái sử dụng và cùng một giá trị ở mọi snapshot.
- Giá là số nguyên VND, không dùng chuỗi định dạng hoặc số thực.
- Thời gian dùng ISO-8601 có timezone UTC hoặc `TIMESTAMP WITH TIME ZONE`.
- `observed_at` là lúc dữ liệu được ghi nhận từ nguồn; `ingested_at` là lúc DE nhận/xử lý dữ liệu. Không thay thế lẫn nhau.
- Giá trị thiếu là `null`, không dùng `0`, `"unknown"` hay chuỗi rỗng để biểu thị thiếu dữ liệu.
- Mỗi record cần chỉ báo nguồn/provenance để AI tạo warning khi dữ liệu không đáng tin cậy.
- DE có thể đổi tên các entities bên dưới, nhưng cần cung cấp mapping/version của contract.

## 3. Dataset bắt buộc cho MVP

### 3.1 Product feature dataset

Một record cho mỗi sản phẩm/cấu hình có thể đề xuất. Đây là nguồn cho candidate generation và content-based score.

| Field logic | Type | Required | Dùng bởi AI | Ghi chú |
| --- | --- | --- | --- | --- |
| `product_id` | string | yes | join, output | Khóa sản phẩm ổn định. |
| `category_id` | string | yes | candidate/filter | MVP yêu cầu `laptop`; taxonomy cần version. |
| `brand` | string | yes | explanation | Chuẩn hóa tên thương hiệu. |
| `model_name` | string | yes | output/explanation | Tên hiển thị của cấu hình. |
| `is_active` | boolean | yes | candidate filter | `false` thì không được đề xuất. |
| `ram_gb` | integer | laptop: yes | hard filter, content | Tổng RAM khả dụng. |
| `storage_gb` | integer | laptop: yes | hard filter, content | Dung lượng lưu trữ chính. |
| `cpu_model` | string | recommended | explanation | Model CPU nguyên gốc/chuẩn hóa. |
| `cpu_benchmark_score` | number 0–100 | laptop: yes | content | Score đã chuẩn hóa theo version benchmark. |
| `gpu_model` | string/null | recommended | explanation | `null` nếu iGPU/không xác định. |
| `gpu_benchmark_score` | number 0–100 | laptop: yes | content | Score chuẩn hóa; iGPU vẫn cần score hợp lệ. |
| `weight_kg` | decimal/null | recommended | content | Dùng suy ra portability. |
| `battery_wh` | decimal/null | recommended | content | Dùng suy ra battery/portability. |
| `display_size_inch` | decimal/null | optional | explanation | Không dùng làm hard constraint ở MVP. |
| `display_resolution` | string/null | optional | content/explanation | Ví dụ `1920x1200`. |
| `display_score` | number 0–100 | laptop: yes | content | Rule/version tính score phải được cung cấp. |
| `portability_score` | number 0–100 | laptop: yes | content | Rule/version tính score phải được cung cấp. |
| `battery_score` | number 0–100 | laptop: yes | content | Rule/version tính score phải được cung cấp. |
| `spec_source_url` | string/null | recommended | provenance | URL/source record dùng xác minh thông số. |
| `spec_observed_at` | timestamp | yes | freshness warning | Lần cuối thông số được xác minh. |
| `completeness_ratio` | decimal 0–1 | yes | data confidence | Tỷ lệ feature bắt buộc/recommended đã có giá trị hợp lệ. |

**Validation tối thiểu:** `ram_gb`, `storage_gb` > 0; các score nằm trong [0, 100]; `completeness_ratio` nằm trong [0, 1]; category laptop không được thiếu các score MVP.

### 3.2 Offer / price / availability dataset

Một record là một chào bán của một supplier cho một `product_id`. AI chọn offer còn hàng và tốt nhất theo quy tắc đã version hóa.

| Field logic | Type | Required | Dùng bởi AI | Ghi chú |
| --- | --- | --- | --- | --- |
| `offer_id` | string | yes | output | Khóa offer ổn định. |
| `product_id` | string | yes | join | Phải tồn tại trong product feature dataset. |
| `supplier_id` | string | yes | output/explanation | Khóa supplier ổn định. |
| `price_vnd` | integer | yes | hard filter, business score | Giá hiện tại, > 0. |
| `stock_quantity` | integer/null | yes | hard filter | `0` là hết hàng; `null` là không rõ và không được coi là còn hàng. |
| `availability_status` | enum | yes | hard filter | Tối thiểu `IN_STOCK`, `OUT_OF_STOCK`, `UNKNOWN`, `PREORDER`. MVP chỉ nhận `IN_STOCK`. |
| `offer_url` | string/null | recommended | output/provenance | Link xác minh/mua hàng. |
| `currency` | string | yes | validation | MVP chấp nhận `VND`. |
| `observed_at` | timestamp | yes | freshness score/warning | Lúc giá/tồn kho được quan sát. |
| `source_name` | string | yes | provenance | Hệ thống hoặc supplier nguồn. |
| `source_confidence` | decimal 0–1 | recommended | business/data score | Độ tin cậy do DE tính hoặc mapping. |

**Quy tắc chọn offer đề xuất:** chỉ dùng offer có `availability_status = IN_STOCK`, `stock_quantity > 0`, currency VND, và `observed_at` trong SLA freshness. Nếu nhiều offer hợp lệ, adapter AI trả offer theo business rule đã chốt (MVP: giá thấp nhất; tie-break: dữ liệu mới hơn, sau đó `offer_id`).

### 3.3 Product–offer snapshot hợp nhất

DE có thể cung cấp hai dataset trên hoặc một view đã join. Nếu là view, phải vẫn giữ cả identity/product features lẫn offer freshness. AI không nên phải join raw Bronze/Silver data.

Contract delivery tối thiểu phải cho phép AI nhận được một `candidate` logic như:

```json
{
  "product_id": "LAP001",
  "category_id": "laptop",
  "ram_gb": 16,
  "storage_gb": 512,
  "cpu_benchmark_score": 84,
  "gpu_benchmark_score": 35,
  "portability_score": 91,
  "battery_score": 87,
  "display_score": 78,
  "completeness_ratio": 0.94,
  "spec_observed_at": "2026-10-06T09:00:00Z",
  "offer_id": "OFF001",
  "supplier_id": "SUP001",
  "price_vnd": 16650000,
  "stock_quantity": 18,
  "availability_status": "IN_STOCK",
  "observed_at": "2026-10-06T09:15:00Z"
}
```

## 4. Freshness, quality và failure behavior

| Data type | Target freshness | Khi quá hạn | AI behavior |
| --- | --- | --- | --- |
| Giá/tồn kho | ≤ 24 giờ | > 24 giờ | Giảm data confidence; > 72 giờ không đề xuất nếu có lựa chọn mới hơn. |
| Product specs | ≤ 90 ngày | > 90 ngày | Vẫn có thể đề xuất, kèm warning. |
| Benchmark/derived score | versioned | version không rõ | Không dùng score đó; warning hoặc loại candidate nếu feature MVP bắt buộc. |

DE cần gửi quality report hoặc các cột đủ để AI tự tính: record count, null rate theo feature, duplicate IDs, orphan `product_id`, tỷ lệ offer hết hàng, và max/median age của dữ liệu.

## 5. Data delivery và interface cần chốt

Trong buổi họp, thống nhất một trong hai cách:

1. **Snapshot/file/table read:** AI đọc snapshot versioned có `snapshot_id`, `generated_at`, schema version.
2. **DE endpoint/view:** trả candidate snapshot cùng metadata freshness/schema version; pagination và retry semantics được chốt rõ.

Cho cả hai cách cần có:

- schema version và changelog;
- timezone và SLA refresh;
- chiến lược backfill/history;
- quyền truy cập và môi trường dev/test/prod;
- sample dataset 20–50 laptop đã kiểm tra tay;
- một contract test hoặc JSON Schema/Avro/DDL tương đương.

## 6. Dữ liệu nên thu thập ngay cho CF sau này

Chưa dùng để rank trong MVP, nhưng cần event chuẩn để tránh mất lịch sử:

| Field logic | Required | Notes |
| --- | --- | --- |
| `event_id` | yes | De-duplicate key. |
| `event_type` | yes | `view`, `compare`, `save`, `add_to_cart`, `purchase`, `dismiss`. |
| `event_at` | yes | Event time có timezone. |
| `product_id` / `offer_id` | yes | Item identity ổn định. |
| `user_id` hoặc consented pseudonymous `session_id` | yes | Không suy luận danh tính từ dữ liệu không consent. |
| `event_source` | yes | WebApp, API, import… |
| `quantity` / `value_vnd` | optional | Cần cho purchase/cart. |
| `consent_status` | yes | AI chỉ dùng dữ liệu hợp lệ theo chính sách. |

Không bật CF chỉ vì đã có events. Cần data-readiness report và offline evaluation tốt hơn content-based baseline.

## 7. Dữ liệu cho RAG sau này

Không phải dependency hiện tại. Khi bắt đầu RAG, cần `document_id`, `product_id`, document type, canonical URL/file location, title, language, chunkable text, source publisher, published/observed time, hash/version và quyền sử dụng.

## 8. Checklist họp với Data Engineer

- [ ] Chốt product/offer identifiers và mapping category.
- [ ] Chốt field list, types, units, allowed nulls và validation rules.
- [ ] Chốt định nghĩa `IN_STOCK`, giá hiện tại và best-offer rule.
- [ ] Chốt `observed_at`, `ingested_at`, timezone và freshness SLA.
- [ ] Chốt cách tính/version cho benchmark, portability, battery, display và completeness scores.
- [ ] Chốt delivery mechanism, schema versioning, snapshot metadata và access.
- [ ] Nhận sample snapshot để AI viết adapter và contract tests.
- [ ] Chốt event taxonomy/consent cho CF tương lai.
