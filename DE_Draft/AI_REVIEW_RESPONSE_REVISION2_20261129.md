# AI review response — RAG revision 2

## Decision

```text
Decision: PARTIAL_APPROVAL
```

Revision 2 đã cung cấp đủ action reports cho ba nhóm yêu cầu. Kết quả dưới đây là **quyết định curated-candidate ở cấp record**, không phải active retrieval approval. `curated` nghĩa là record đủ điều kiện đưa vào curated candidate batch tiếp theo sau khi license/provenance gate được xử lý; record vẫn không được chunk/embed/active khi license còn pending.

## Tổng hợp

| Nhóm | Tổng | Curated candidate | Quarantine |
|---|---:|---:|---:|
| Spec sheet | 5.660 | 4.552 | 1.108 |
| Warranty | 73 | 0 | 73 |
| Toàn revision 2 | 5.733 | 4.552 | 1.181 |

### Spec sheet

- 5.660 records reviewed.
- 415 records có `mapping_validation=uncertain` → quarantine.
- 797 records thuộc `unresolved_shared_content` → quarantine.
- Hai nhóm có overlap 50 records; vì vậy số record quarantine spec là 1.108, không phải 415 + 797.
- 4.552 records còn lại có `mapping_validation=matched` và `duplicate_scope=product_specific` → `scope_decision=product`, `review_decision=curated`.

Các 4.552 record chỉ được gọi là **curated candidate**. Review revision 2 không trực tiếp xác nhận toàn bộ CPU/GPU/RAM/storage/display/pin/cổng, đơn vị, phủ định và text fidelity bằng source độc lập. DE cần giữ nguyên text/provenance và chạy thêm quality gate trước active use.

### Warranty exact segments

- 73/73 có `warranty_exact_status=exact_match`.
- Exact match xác nhận segment được extract đúng từ raw HTML/table/heading; không xác nhận claim có đúng scope áp dụng cho product hay không.
- 0 record được curated.
- Tất cả giữ quarantine do scope/license/applicability chưa đủ để promote.

Phân loại scope provisional:

```text
retailer_policy: 53
product_claim: 13
insufficient_evidence: 6
promotion_or_campaign: 1
model_family_claim: 0
```

Các record generic như `Bảo hành tận nơi 1 đổi 1`, `Bảo hành tận nơi sử dụng` hoặc nội dung lặp/shared được giữ `retailer_policy` provisional hoặc quarantine. Claim có thời hạn/chủ thể/điều kiện rõ hơn được gắn `product_claim` provisional, nhưng chưa được coi là warranty product-specific đã approved. Record có campaign/time-bound language được gắn `promotion_or_campaign`.

## Scope và quyết định

### Được chuyển sang curated candidate

Chỉ nhóm spec thỏa đồng thời:

```text
mapping_validation = matched
AND duplicate_scope = product_specific
AND document_type = spec_sheet
```

Tổng: **4.552 records**.

Output không sửa document gốc; mỗi record giữ nguyên `document_id`, `product_key`, content và provenance gốc. Các record này có thể được DE đưa vào curated batch mới với `curation_status=candidate`, không được ghi đè revision 2.

### Phải quarantine

- 415 mapping uncertain;
- 797 unresolved shared-content records, trong đó 50 cũng mapping uncertain; tổng spec quarantine 1.108;
- toàn bộ 73 warranty candidates;
- mọi record có license pending cho đến khi license operation được xác nhận.

## Provenance và license

Revision 2 đã làm rõ:

```text
gold_snapshot_id = 5582750431266143111
source_snapshot_id = not_applicable: source Batch B null; derived from Gold snapshot
```

Điều này giúp ghi rõ gap thay vì để null, nhưng `source_snapshot_id` vẫn chưa phải lineage source độc lập. Đề nghị DE xác nhận bằng văn bản rằng Gold snapshot đủ làm source lineage cho Batch B, hoặc cung cấp source/crawl snapshot thật.

```text
license: PENDING
approved_domains: []
store_text: pending
clean_text: pending
chunk: pending
embed: pending
store_vector: pending
cite_source: pending
display_excerpt: pending
```

Do đó:

- `curated candidate` được phép tạo và review tiếp;
- chưa được active retrieval;
- chưa được chunk/embed/store vector toàn batch;
- chưa được cite hoặc display excerpt cho end user.

## Files

- `revision2_record_review_results.jsonl`: 5.733 records, đầy đủ decision/scope.
- `revision2_warranty_review_results.jsonl`: 73 warranty records.
- `revision2_shared_content_review_results.jsonl`: 797 shared-content records.
- `revision2_mapping_uncertain_review_results.jsonl`: 415 mapping-uncertain records.
- `REVISION2_REVIEW_SUMMARY.json`: tổng hợp.

## Next action cho DE

1. Tạo curated candidate batch mới gồm 4.552 spec records, giữ reference tới revision 2 và không overwrite raw.
2. Với 415 mapping uncertain, gửi authoritative product reference hoặc mapping evidence để review lại.
3. Với 797 shared-content records, tách rõ product-specific, model-family, retailer policy/template và promotion; không đưa unresolved records vào product evidence.
4. Với 73 warranty, giữ exact segment nhưng bổ sung applicability/scope/condition/source evidence; không biến exact extraction thành approval.
5. Chốt license operations và lineage `source_snapshot_id` trước chunking/embedding.

```text
Final status: PARTIAL_APPROVAL
Curated candidate spec scope: 4,552
Warranty curated scope: 0
Active retrieval: NOT APPROVED
Chunking/embedding: NOT APPROVED while license is pending
```
