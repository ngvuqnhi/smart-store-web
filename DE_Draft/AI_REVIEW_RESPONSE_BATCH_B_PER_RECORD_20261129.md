# AI review response — Batch B per-record deliverables

## Decision

```text
Decision: PARTIAL_APPROVAL
```

Đã tạo đủ hai file per-record:

- `spec_review_results.jsonl`: 500 records, mỗi dòng một `document_id`.
- `warranty_review_results.jsonl`: 73 records, mỗi dòng một `document_id`.
- `RAG_REVIEW_SUMMARY_20261129.json`: thống kê tổng hợp, reconciliation và license.

## Phương pháp và giới hạn

Review này là **offline heuristic review**, chạy trên quality samples và Batch B đã bàn giao. Các kiểm tra thực hiện gồm: đối chiếu sample với Batch B, title/URL token alignment, duplicate content-hash scan, claim segment integrity và nhận diện dấu hiệu promotion/template.

Tôi **không fetch 500 source URL** và không có authoritative product reference độc lập để xác minh toàn bộ sản phẩm. Vì vậy không được diễn giải kết quả này là human/source approval. Các field text fidelity được đánh dấu `uncertain` toàn bộ; mapping/contamination chỉ đánh dấu `fail/found` khi có tín hiệu deterministic rõ, còn lại `uncertain`.

Theo nguyên tắc fail-closed, tất cả record vẫn `review_decision=quarantine`. Không record nào được approve để active retrieval, chunking hoặc embedding.

## Spec review

```text
total_reviewed: 500
approved: 0
quarantine: 500
rejected: 0
mapping_failures: 153
mapping_uncertain: 347
fidelity_failures: 0
fidelity_uncertain: 500
contamination_count: 67
contamination_uncertain: 433
```

`mapping_failures` chủ yếu là title/URL numeric token mismatch hoặc sample-vs-Batch B mismatch được phát hiện bằng kiểm tra deterministic. `contamination_count` là record thuộc content-hash group dùng cho nhiều `product_key`; đây là tín hiệu template/shared content hoặc contamination cần DE phân loại, chưa tự động kết luận mọi record là sai.

Không có `fidelity_failures` được certify vì không có source/reference độc lập. Điều này không có nghĩa 500 record đã pass CPU/GPU/RAM/storage/display/pin/ports, units, decimals, negations hoặc label/value boundary; các trường đó đều `uncertain`.

## Warranty review

```text
total_reviewed: 73
product_claim: 18       # provisional offline classification
model_family_claim: 0
retailer_policy: 47     # provisional, based mainly on shared hash groups
promotion_or_campaign: 1
insufficient_evidence: 7
approved: 0
quarantine: 73
rejected: 0
```

Các scope trên chỉ là phân loại sơ bộ để hỗ trợ DE xử lý. `claim_decision` không được dùng như license/source approval. Các candidate có shared content hash trên nhiều product được gắn provisional `retailer_policy`; DE cần xác nhận scope thật. Claim có dấu hiệu thời hạn/promotion được giữ ở `promotion_or_campaign` hoặc quarantine.

## Reconciliation

```text
missing_document_ids: 0
duplicate_document_ids: 0
records_not_in_sample: 0
```

Tất cả 500 spec sample và 73 warranty candidate đều có mặt trong Batch B, ID unique trong từng output và không có record sample nào bị thiếu.

Provenance issues còn lại:

- source URL chưa được independently fetched trong review này;
- `source_snapshot_id` đang null trên toàn bộ Batch B;
- `gold_snapshot_id` có mặt nhưng cần DE xác nhận là snapshot thật của toàn batch;
- license vẫn pending.

## License

```text
approved_domains: []
license_status: PENDING
```

Chưa approve các operation sau cho active/production corpus:

```text
store_text: false
clean_text: false
chunk: false
embed: false
store_vector: false
cite_source: false
display_excerpt: false
```

Raw quarantine export vẫn được giữ để review và lineage; `store_text=false` ở trên nghĩa là chưa được promote hoặc sử dụng trong active/production retrieval.

## File format và nguyên tắc bảo toàn

Hai file JSONL chỉ chứa các field review được yêu cầu, không thay đổi `document_id` hoặc `product_key`, không sửa `content_hash` và không sửa nội dung gốc. Batch B gốc không bị overwrite.

Mỗi `review_reason` nêu rõ rằng đây là offline review và record phải quarantine. Với lỗi deterministic, lý do nêu tín hiệu cụ thể; với phần chưa thể xác minh, dùng `uncertain` thay vì suy đoán pass/fail.

## Next action

Để tạo curated batch có record `approved`, cần thêm source-level verification từ DE (canonical source snapshot/content/reference) hoặc human review có authoritative product/warranty reference. Sau đó cập nhật decision thực tế ở một output curated batch mới; không overwrite raw Batch B và không chạy chunking/embedding toàn batch khi license chưa được approve.
