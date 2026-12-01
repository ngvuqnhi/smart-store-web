# Yêu cầu team AI review Batch B — RAG retailer evidence

**Batch:** `rag-retailer-evidence-curated-20261128`  
**Mục đích:** review chất lượng và xác định phạm vi có thể đưa vào curated batch tiếp theo.  
**Trạng thái:** toàn bộ dữ liệu vẫn `retrieval_status=quarantined`; `license_status=pending`. Chưa chunking, chưa embedding, chưa active retrieval.

## File cần review

### Batch B

- `D:/lakehouse-pipelines/data/rag_document_crawl/batch=rag-retailer-evidence-curated-20261128/documents.jsonl`
- `D:/lakehouse-pipelines/data/rag_document_crawl/batch=rag-retailer-evidence-curated-20261128/manifest.json`
- `D:/lakehouse-pipelines/data/rag_document_crawl/batch=rag-retailer-evidence-curated-20261128/reconciliation.json`

### Quality sample và warranty candidates

- `D:/lakehouse-pipelines/data/rag_document_crawl/ai_review_package/spec_sheet_stratified_sample.jsonl`
- `D:/lakehouse-pipelines/data/rag_document_crawl/ai_review_package/warranty_claim_dominant_candidates.jsonl`
- `D:/lakehouse-pipelines/data/rag_document_crawl/ai_review_package/sample_manifest.json`
- `D:/lakehouse-pipelines/data/rag_document_crawl/ai_review_package/AI_REVIEW_SAMPLE_README.md`

## 1. Phạm vi và số liệu

Batch B được tạo từ `rag-full-current-products-20261127`, không refetch và không sửa batch gốc. Có 5.733 candidate documents:

- 5.660 `spec_sheet`;
- 73 `warranty_claim` candidate.

Không đưa vào Batch B: 3.128 `promotion_only`, 710 `mixed`, 134 `policy_only`, 42 `insufficient_evidence` warranty records.

## 2. Review 500 spec_sheet sample

Sample được chọn deterministic theo 30 tầng `source_name × category_code`.

Kiểm tra:

- `product_key` có map đúng sản phẩm/variant không;
- `product_name`, title, model và text có nhất quán không;
- `source_url` có đúng product page không;
- có cross-product contamination hoặc nhầm model gần tên không;
- CPU/GPU, RAM/storage, display, pin, cổng, OS có bị mất/đảo không;
- đơn vị, số thập phân, ký hiệu kỹ thuật và phủ định (`không hỗ trợ`, `NoOS`) có được giữ không;
- label/value có đúng quan hệ không;
- text có còn menu/footer/breadcrumb/promotion đáng kể không;
- `mapping_status=matched` có đáng tin cậy trong sample không.

Lưu ý: `matched` hiện chỉ là deterministic source-URL mapping, chưa phải human approval.

Vui lòng báo cáo số record pass, cần sửa, quarantine; lỗi theo domain/category; và có thể approve toàn bộ hay chỉ approve một phạm vi.

## 3. Review 73 warranty candidates

Với từng candidate, xác nhận:

- claim có đúng product/variant không;
- có thời hạn, phạm vi, nơi/đơn vị và điều kiện áp dụng không;
- có phải policy chung retailer không;
- còn promotion/navigation không;
- `usable_claim_segments` có giữ nguyên nghĩa nguồn không.

Gán mỗi candidate vào một nhóm:

```text
product_claim
model_family_claim
retailer_policy
promotion_or_campaign
insufficient_evidence
reject_pending_fixes
```

Không approve các claim chung như `Đổi mới 30 ngày`, `Bảo hành tận nơi` hoặc `Bảo hành toàn cầu` nếu thiếu scope/điều kiện rõ ràng.

## 4. Reconciliation và provenance

Đối chiếu `documents.jsonl`, `manifest.json`, `reconciliation.json` và `sample_manifest.json`:

- document/type/scope counts;
- unique và duplicate `document_id`;
- unique và duplicate `content_hash`;
- mọi record có `product_key`, `source_url`, `content_hash`, `fetched_at`;
- `source_document_id`, `parent_document_id`, batch/snapshot provenance;
- không có product ngoài source batch;
- document text là text nguồn đã làm sạch, không phải LLM summary.

Nếu có chênh lệch, ghi rõ:

```text
field / expected / actual / affected records / severity
```

## 5. License và retrieval safety

Hiện tất cả record là:

```text
retrieval_status = quarantined
license_status = pending
```

Xác nhận phạm vi license cần có trước khi active: lưu text, chunk, embedding, trích dẫn và hiển thị cho end user. Nếu license chưa rõ, giữ quarantine.

Chưa approve active retrieval, chunking hoặc embedding toàn batch ở bước này.

## 6. Quyết định cần gửi lại

```text
APPROVE_FOR_CURATED
PARTIAL_APPROVAL
REJECT_PENDING_FIXES
APPROVE_FOR_CHUNKING
```

`APPROVE_FOR_CHUNKING` chỉ dùng cho phạm vi đã pass quality, mapping, scope và license; không dùng cho toàn batch nếu còn blocker.

## 7. Format phản hồi

```text
Decision: APPROVE_FOR_CURATED | PARTIAL_APPROVAL | REJECT_PENDING_FIXES | APPROVE_FOR_CHUNKING
Reviewed batch: rag-retailer-evidence-curated-20261128

Spec review:
- Records checked:
- Pass:
- Needs fix:
- Quarantine:
- Mapping: PASS / PARTIAL / FAIL
- Text fidelity: PASS / PARTIAL / FAIL
- Cross-product contamination: count and examples
- Approved domains/categories:

Warranty review:
- Candidates checked:
- product_claim:
- model_family_claim:
- retailer_policy:
- promotion_or_campaign:
- insufficient_evidence:
- reject_pending_fixes:

Reconciliation: PASS / FAIL
Provenance: PASS / PARTIAL / FAIL
License: APPROVED / PENDING / REJECTED
Approved domains and permitted operations:

Blockers:
1. document_id / product_key / field / issue / severity

Recommendation:
- curated scope:
- excluded scope:
- next action:
```

## 8. Giới hạn

Dù `APPROVE_FOR_CURATED`, chưa được tự động:

- bật active retrieval;
- chunk/embed toàn batch;
- dùng document thay catalog price/stock/hard constraints;
- coi retailer policy/promotion là warranty product-specific.

Pipeline sau review:

```text
AI review -> curated batch mới -> deterministic chunking -> lexical benchmark
-> opt-in embedding phạm vi nhỏ -> so sánh retrieval -> active retrieval nếu đạt gate
```
