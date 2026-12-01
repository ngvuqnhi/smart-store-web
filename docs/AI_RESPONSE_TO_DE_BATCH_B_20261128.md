# Phản hồi AI review — Batch B RAG retailer evidence

**Reviewed batch:** `rag-retailer-evidence-curated-20261128`  
**Source batch:** `rag-full-current-products-20261127`  
**Review scope:** manifest, reconciliation, README, `documents.jsonl`, AI review request và quality-sample contract

## Decision

```text
Decision: PARTIAL_APPROVAL
```

Batch B đủ điều kiện để **tiếp tục AI quality review và curated review có kiểm soát**. Batch chưa đủ điều kiện để `APPROVE_FOR_CHUNKING`, active retrieval hoặc production use.

Có thể cho phép DE giữ nguyên batch immutable, dùng 500 spec sample + 73 warranty candidates để review record-level, và chuẩn bị một curated batch mới chỉ gồm record đã pass. Không promote toàn bộ 5.733 record.

## 1. Đối chiếu số liệu và provenance

Đã xác nhận các số liệu chính:

| Hạng mục | Kết quả |
|---|---:|
| Input documents | 9.747 |
| Batch B output | 5.733 |
| `spec_sheet` | 5.660 |
| `warranty_claim` candidates | 73 |
| `retrieval_status=quarantined` | 5.733 |
| `license_status=pending` | 5.733 |
| Duplicate `document_id` | 0 |
| Unique `content_hash` | 5.277 |
| Duplicate hash groups | 345 |
| Missing `product_key` | 0 |
| Missing `source_url` | 0 |
| Missing `content_hash` | 0 |
| Missing `fetched_at` | 0 |
| Missing `gold_snapshot_id` | 0 |
| Missing `source_document_id` | 0 |
| Missing `parent_document_id` | 0 |

Reconciliation về số lượng, document type và quarantine status là **PASS** trong phạm vi các file đã nhận. Không thấy duplicate `document_id` hoặc record thiếu các field provenance tối thiểu nêu trên.

Tuy nhiên, `source_snapshot_id` đang null trên toàn bộ 5.733 record. Vì vậy provenance hiện là **PARTIAL**: có `gold_snapshot_id`, nhưng chưa có source/Silver snapshot tương ứng để truy ngược đầy đủ lineage. DE cần bổ sung hoặc giải thích rõ vì sao field này không áp dụng cho Batch B.

`gold_snapshot_id=5582750431266143111` xuất hiện nhất quán trong sample đã kiểm tra. Cần xác nhận đây là snapshot ID hợp lệ của toàn batch, không chỉ là giá trị demo được copy từ source export.

## 2. Vấn đề quan trọng: scope đang over-claim

`manifest.json` và `reconciliation.json` ghi:

```text
scope_counts.product_claim = 5733
```

Điều này chưa phù hợp với trạng thái review hiện tại. 5.660 spec sheet có thể được xem là **product-specific candidate** vì được map bằng source URL deterministic, nhưng `mapping_status=matched` chưa phải human/AI approval.

Đặc biệt, 73 warranty candidates chưa được xác nhận là product claim. Trong chính request, DE yêu cầu AI phân loại lại thành `product_claim`, `model_family_claim`, `retailer_policy`, `promotion_or_campaign`, `insufficient_evidence` hoặc `reject_pending_fixes`.

Do đó đề nghị sửa semantic của scope hiện tại:

```text
spec_sheet: product_claim_candidate hoặc product_scoped_candidate
warranty_claim: claim_dominant_candidate / pending_scope_review
```

Không nên ghi `product_claim` cho toàn bộ 5.733 trước khi review xong. Đây là blocker về metadata/semantics, nhưng không phải lý do phải reject raw batch; chỉ cần giữ quarantine và phát hành manifest/reconciliation đã chỉnh hoặc ghi rõ field này là candidate scope.

## 3. Đánh giá spec sheet sample

`spec_sheet_stratified_sample.jsonl` và `sample_manifest.json` phù hợp để review:

- 500 record;
- 30 strata theo `source_name × category_code`;
- deterministic selection;
- kiểm tra mapping model/variant, URL, field fidelity, đơn vị, phủ định và contamination.

Hiện chưa thể kết luận `Mapping: PASS` hoặc `Text fidelity: PASS` cho toàn bộ 5.660 chỉ từ metadata. `mapping_method=source_url_deterministic_pending_review` là tín hiệu tốt cho bước review, nhưng không thay thế kiểm tra nội dung.

Sample đã cho thấy cần đặc biệt kiểm tra:

- title/URL/model hoặc variant lệch nhau;
- RAM/storage/display/CPU/GPU bị nhầm giữa các variant gần tên;
- field/value lặp `: :` nhưng không làm mất nghĩa;
- đơn vị, số thập phân, phủ định `Không`, `NoOS`, `không hỗ trợ`;
- content có menu/footer/promotion hoặc text của sản phẩm khác;
- các giá trị đáng ngờ cần đối chiếu source, không tự sửa bằng suy đoán.

Tạm đánh giá:

```text
Mapping: PARTIAL — deterministic URL match, chưa human/AI verified
Text fidelity: PENDING REVIEW
Cross-product contamination: chưa có số liệu review, chưa được claim là 0
Approved spec scope: chưa cấp cho toàn batch
```

## 4. Đánh giá warranty candidates

73 candidate được đưa vào Batch B đúng với mục đích review, nhưng không được coi là 73 approved warranty claims.

Các claim như `Bảo hành tận nơi`, `Đổi mới 30 ngày`, `Bảo hành toàn cầu` hoặc `bảo hành chính hãng` chỉ được xếp `product_claim` khi có đủ scope/điều kiện/thời hạn/nơi áp dụng và không phải promotion chung.

Cần phân loại từng record vào một nhóm duy nhất:

```text
product_claim
model_family_claim
retailer_policy
promotion_or_campaign
insufficient_evidence
reject_pending_fixes
```

Các duplicate hash group, đặc biệt template warranty lặp trên nhiều sản phẩm, cần được đưa vào `retailer_policy` hoặc `template/policy` nếu nội dung không chứng minh product-specific scope.

Tạm đánh giá warranty:

```text
73 candidates checked: 73
product_claim: chưa chốt trước AI review
other groups: chưa chốt trước AI review
Decision: giữ toàn bộ quarantine
```

## 5. License và operations

```text
License: PENDING
Active retrieval: NOT APPROVED
Chunking/embedding toàn batch: NOT APPROVED
```

Cần xác nhận license cho từng source và operation riêng: lưu text, làm sạch, chunking, embedding, lưu vector, trích dẫn URL và hiển thị đoạn trích cho end user. `license_note` dạng prototype/pending hiện chưa phải license approval.

Batch cũng cần giữ các thông tin vận hành để audit:

- schema version;
- batch ID và source batch ID;
- snapshot ID hợp lệ;
- thời điểm crawl/fetch UTC;
- cách canonicalize text trước khi hash;
- quy tắc update/supersede khi source thay đổi;
- retention và quyền truy cập raw document.

## 6. Quyết định phạm vi được phép

Được phép:

- tiếp tục review 500 spec sample;
- review 73 warranty candidates;
- tạo review labels và quality report ở record level;
- tạo curated candidate list riêng, không overwrite raw Batch B;
- chuẩn bị deterministic chunking test trên một tập nhỏ đã được AI approve và license cho phép;
- benchmark lexical trên dữ liệu đã được đánh dấu curated/quarantine rõ ràng.

Chưa được phép:

- đưa toàn bộ 5.733 record vào active retrieval;
- `APPROVE_FOR_CHUNKING` cho toàn batch;
- embedding toàn batch khi license còn pending;
- coi 73 warranty candidates là product warranty đã xác nhận;
- coi retrieval score là mức phù hợp sản phẩm;
- dùng document text để thay catalog price, stock hoặc hard constraints;
- ghi đè Batch B raw để “sửa” lỗi; mọi correction phải tạo curated/review output mới và giữ lineage.

## 7. Việc DE cần làm tiếp

1. Sửa hoặc chú thích `scope_counts.product_claim=5733` thành candidate scope; không pre-label 73 warranty là product claim.
2. Bổ sung `source_snapshot_id` hoặc giải thích chính thức field này không áp dụng; xác nhận `gold_snapshot_id` là snapshot thật của Batch B.
3. Gửi review worksheet/result cho 500 spec record với các nhãn mapping, text fidelity, contamination và decision.
4. Gửi classification result cho từng 73 warranty candidate.
5. Tạo duplicate hash report theo scope: product-specific, model-family, retailer template/policy, promotion hoặc unresolved.
6. Giữ raw Batch B immutable; tạo curated batch mới có `review_decision`, `review_reason`, `reviewed_at`, `reviewer_scope` và reference tới parent document.
7. Chỉ sau khi license + mapping + quality gate đạt mới chạy deterministic chunking; chunk phải giữ parent ID, offsets, hash, product key/scope và provenance.

## 8. Kết luận ngắn gửi DE

```text
Decision: PARTIAL_APPROVAL
Reviewed batch: rag-retailer-evidence-curated-20261128

Batch B passes basic count/manifest/reconciliation checks and contains the required
quarantine/provenance fields for controlled AI review. It does not pass approval for
active retrieval or whole-batch chunking/embedding.

The main metadata issue is that scope_counts.product_claim=5733 overstates the current
review status, especially for the 73 warranty candidates. Treat those records as
candidates until AI classifies their actual scope. source_snapshot_id is null for all
records and must be supplied or explicitly explained for lineage completeness.

Proceed with record-level review of the 500 stratified spec samples and 73 warranty
candidates. After review, create a new curated batch; do not overwrite the immutable
raw Batch B. License remains pending.
```

**Final status:** `PARTIAL_APPROVAL — controlled AI review/curation only`.
