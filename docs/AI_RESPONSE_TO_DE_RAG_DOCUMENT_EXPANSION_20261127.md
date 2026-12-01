# Phản hồi DE — mở rộng dữ liệu tài liệu cho RAG

**Project:** ChatbotRecommendation_LakeHouse / Shopping Advisor Agent  
**Phạm vi:** document/evidence phục vụ RAG cho Agent  
**Trạng thái:** cho phép DE chuẩn bị và export dữ liệu mở rộng; chưa promote trực tiếp vào active retrieval

## 1. Quyết định

```text
Decision: APPROVE_FOR_DOCUMENT_COLLECTION_AND_QUARANTINED_INGESTION
```

DE có thể bắt đầu lấy và bàn giao tài liệu mở rộng cho RAG. Trước mắt, dữ liệu phải đi qua **quarantine** và quality gate; chưa đưa thẳng vào production retrieval, chưa tự động chunk/embedding toàn bộ dữ liệu chưa được reconcile.

Lý do là Agent hiện đã có evidence ingestion, lexical retrieval và Gemini embeddings opt-in, nhưng document repository thật và benchmark trên dữ liệu thật chưa hoàn tất. Agent cần tài liệu để phát triển song song, song dữ liệu chưa xác minh không được làm bằng chứng cho câu trả lời.

`PARTIAL_APPROVAL` của gói `rag-full-current-products-20261127` được hiểu là:

- `spec_sheet`: được tiếp tục review/curation có kiểm soát;
- `warranty`: được tiếp tục thu thập và phân loại, nhưng candidate vẫn quarantine;
- tài liệu mở rộng mới: được lấy nếu có mapping/provenance/license tối thiểu và được bàn giao ở trạng thái quarantine;
- chưa có phê duyệt cho active retrieval hoặc production use.

## 2. Mục tiêu dữ liệu RAG

RAG không chỉ phục vụ một soft intent như “nhẹ” hoặc “pin tốt”. Agent cần tra cứu tài liệu để trả lời các câu hỏi về:

- hướng dẫn sử dụng, cài đặt, vận hành và xử lý lỗi;
- thông số chi tiết hoặc giải thích thông số mà catalog không biểu diễn đủ;
- khả năng nâng cấp, cổng kết nối, tương thích và giới hạn sử dụng;
- bảo hành, phạm vi, thời hạn, điều kiện và nơi tiếp nhận;
- review hoặc trải nghiệm sử dụng có ghi rõ biến thể, tác vụ và điều kiện đo;
- benchmark/kết quả kiểm thử, nhưng phải giữ nguyên điều kiện thử và không biến kết quả thành fact tổng quát;
- mô tả tính năng, phụ kiện, nội dung trong hộp và các lưu ý chính hãng.

Giá, tồn kho, offer, thuộc tính filterable và thông số dùng để hard constraint vẫn lấy từ catalog/serving DB. Không dùng RAG text để thay thế catalog khi trả giá, stock hoặc thông số cấu trúc.

## 3. Ưu tiên loại tài liệu

DE có thể thu thập theo thứ tự ưu tiên sau:

| Ưu tiên | `document_type` đề xuất | Mục đích |
|---|---|---|
| P0 | `manual` / `user_manual` | Hướng dẫn sử dụng, cài đặt, xử lý lỗi |
| P0 | `official_spec` / `datasheet` | Thông số chi tiết từ hãng |
| P0 | `warranty_policy` / `warranty_claim` | Claim bảo hành có scope rõ |
| P1 | `compatibility` / `upgrade_guide` | Nâng cấp, tương thích, giới hạn |
| P1 | `official_product_description` | Tính năng, phụ kiện, nội dung hộp |
| P1 | `benchmark` / `test_report` | Kết quả đo kèm điều kiện và nguồn |
| P2 | `expert_review` / `user_review` | Trải nghiệm, trade-off, hạn chế thực tế |
| P2 | `retailer_policy` | Chính sách chung của retailer, không gắn mặc định vào sản phẩm |

Không cần giới hạn đầu vào ở PDF hoặc HTML. Text đã làm sạch từ crawler được chấp nhận nếu vẫn giữ document gốc/lineage, URL và metadata. PDF/HTML cần được chuẩn hóa thành document records trước khi bàn giao; pipeline AI hiện không tự crawl hoặc tự đọc PDF/HTML.

## 4. Mapping identity bắt buộc

Mỗi tài liệu product-specific phải map được tới đúng sản phẩm/variant:

- `product_key` theo identity hiện hành của Gold/serving layer;
- `product_name` hoặc title tại thời điểm crawl;
- model/variant/SKU/MPN/part number nếu source có;
- `category_code`;
- `source_name` và `source_url`;
- `document_type` và `document_scope`;
- `observed_at` hoặc `fetched_at` theo UTC;
- `content_hash`;
- trạng thái mapping và cách mapping.

Nếu tài liệu chỉ map được tới model family, brand, retailer hoặc policy chung thì **không gắn giả thành product-specific**. Hãy dùng scope tương ứng, ví dụ `model_family`, `brand`, `retailer_policy`, hoặc giữ quarantine.

Nếu model/variant trong title, URL và nội dung mâu thuẫn, hoặc không phân biệt được các model gần tên, record phải có:

```text
mapping_status = unverified
retrieval_status = quarantined
```

Không dùng LLM để đoán mapping rồi promote tự động.

## 5. Document contract tối thiểu

DE bàn giao JSONL hoặc JSON export, mỗi dòng một document parent. Hình thức JSON có `documents` array cũng được nếu có thể tái tạo JSONL deterministic.

Ví dụ tối thiểu:

```json
{
  "batch_id": "rag-full-current-products-20261127",
  "document_id": "manual-<stable-id>|<source-name>",
  "document_type": "manual",
  "document_scope": "product",
  "product_key": "<gold-product-key>",
  "product_name": "<title-at-source>",
  "model": "<model-or-mpn-if-known>",
  "category_code": "laptop",
  "source_name": "<domain-or-publisher>",
  "source_url": "https://example.com/source",
  "text": "<clean source text, not an LLM summary>",
  "language": "vi",
  "content_format": "clean_text",
  "content_hash": "<sha256-of-canonical-text>",
  "fetched_at": "2026-11-27T00:00:00Z",
  "observed_at": "2026-11-27T00:00:00Z",
  "mapping_status": "matched",
  "mapping_method": "source_url_plus_model_token",
  "retrieval_status": "quarantined",
  "license_status": "pending",
  "license_note": "<source/use restriction or pending note>",
  "is_mock": false
}
```

Tên field có thể điều chỉnh theo export thật, nhưng phải có mapping rõ sang contract trên. `product_id` trong ingestion AI hiện là logical product identity; với dữ liệu thật cần thống nhất dùng `product_key`, hoặc export thêm alias `product_id` nhưng không được để hai giá trị mâu thuẫn.

Các field vận hành nên có thêm nếu DE đã có:

```text
source_document_id
source_snapshot_id
gold_snapshot_id
crawl_batch_id
parent_document_id
canonical_url
content_language
mime_type
license_reference
retrieval_status_reason
supersedes_document_id
```

`gold_snapshot_id` đặc biệt cần có ở export Gold/catalog để provenance và audit không chỉ dựa trên `source_snapshot_id`.

## 6. Phân loại scope và nội dung không được trộn

DE cần tách ít nhất các nhóm sau:

```text
product_claim
model_family_claim
brand_policy
retailer_policy
promotion_or_campaign
navigation_or_template
insufficient_evidence
```

Một policy retailer xuất hiện trên nhiều URL sản phẩm không tự trở thành warranty riêng của từng sản phẩm. Nếu cùng một `content_hash` xuất hiện trên hàng nghìn sản phẩm, cần tạo duplicate/template report và xác định scope trước khi retrieval.

Warranty candidate phải giữ nguyên claim, điều kiện, thời hạn, phạm vi, nơi bảo hành và thời điểm áp dụng. Các câu như `Đổi mới 30 ngày` hoặc `Bảo hành tận nơi` chưa đủ nếu không biết điều kiện/scope. Promotion có thời gian áp dụng phải tách khỏi warranty mặc định.

Review cần giữ attribution và điều kiện:

```text
claim_text
source_author_or_publisher
review_observed_at
product_variant
use_case_or_test_condition
claim_polarity
```

Review là claim của nguồn, không được biến thành catalog fact. Nếu nhiều nguồn trái chiều, giữ các evidence riêng và để Agent trình bày trade-off/độ chắc chắn; chưa có phép majority vote tự động.

## 7. Trạng thái và đường đi dữ liệu

Đề nghị DE dùng state machine tối thiểu:

```text
collected
  -> normalized
  -> quarantined
  -> ai_reviewed
  -> curated
  -> chunked
  -> embedded
  -> active
```

Các lỗi mapping, thiếu provenance, license pending, promotion/template contamination hoặc text không đủ tin cậy phải đi vào `quarantined`/`rejected`/`superseded`, không xóa raw record.

AI có thể nhận bản quarantine để kiểm tra và benchmark, nhưng retriever production phải filter không lấy `quarantined`. Chỉ record đã qua curated gate mới được chunk và embedding cho corpus active. Chunk phải giữ:

- `parent_document_id`;
- `document_id`/`chunk_id` ổn định theo content hash và offset;
- `product_key` và scope;
- source URL, timestamp, content hash;
- `start_offset`, `end_offset`;
- document type và license status.

Chunk không được cắt làm mất điều kiện đo, phủ định, đơn vị, phạm vi warranty hoặc quan hệ label/value. Chunking deterministic được ưu tiên trước embedding; không lưu riêng embedding mà mất parent/provenance.

## 8. Package DE cần bàn giao cho mỗi batch

Mỗi batch mở rộng nên có:

1. `documents.jsonl` hoặc export tương đương;
2. `manifest.json` có tổng record, tổng product, phân bố theo source/category/type/scope/status;
3. `reconciliation.json` hoặc bảng đối soát product-level và document-level;
4. `duplicate_report` cho duplicate `document_id`, `content_hash` và canonical URL;
5. `mapping_report` gồm matched/unverified/ambiguous/missing;
6. `license_report` theo source và document type;
7. `quality_sample` phân tầng để AI review;
8. README mô tả sampling rule, schema version, hash, cách reproduce và các known limitations.

Manifest cần chứng minh ít nhất:

```text
input_product_count
document_count
product_with_document_count
product_without_document_count
fetch_failed_count
no_evidence_count
document_type_counts
scope_counts
status_counts
source/category strata
unique_document_id_count
unique_content_hash_count
duplicate_hash_group_count
sample_sha256
```

Product-level outcome như `fetch_failed` và `no_evidence` không được ghi thành document rỗng rồi đưa vào corpus. Chúng phải nằm trong crawl outcome/reconciliation riêng.

## 9. Acceptance gate cho batch đầu tiên

### Gate A — Reconciliation

CSV, document JSONL và manifest phải reconcile được. Chênh lệch như `15 records without document` so với `36 quarantine` phải có định nghĩa và bảng giải thích, không chỉ ghi tổng số.

### Gate B — Mapping

Sample phân tầng theo source/category/document type phải kiểm tra model/variant, URL, product key và cross-product contamination. Record không rõ mapping giữ quarantine.

### Gate C — Text fidelity

Review sample phải xác nhận không mất hoặc đảo CPU/GPU/RAM/storage/display/battery/ports, đơn vị, số thập phân, ký hiệu kỹ thuật và phủ định như `Không`, `NoOS`, `không hỗ trợ`. Nội dung field/value lặp dấu hoặc nhiễu retailer có thể normalize trình bày, nhưng không được thay đổi nghĩa.

### Gate D — Scope/license

Source/license phải được xác nhận cho phạm vi lưu trữ, chunking, embedding, trích dẫn và hiển thị. Trong lúc pending, record chỉ dùng cho kiểm thử quarantine.

### Gate E — Retrieval safety

Test phải xác nhận retriever:

- không lấy quarantined record vào active corpus;
- không trả evidence khác product;
- giữ provenance và parent document;
- coi thiếu evidence là `unknown`, không phải bằng chứng phủ định;
- không coi retrieval score là mức phù hợp cá nhân;
- không dùng document text để ghi đè catalog price/stock/hard constraints.

## 10. Phạm vi DE có thể bắt đầu ngay

DE có thể bắt đầu với batch mở rộng theo thứ tự:

1. HDSD/datasheet chính thức cho các product/variant đã có `product_key` rõ;
2. compatibility/upgrade và official product description;
3. warranty claim đã tách khỏi policy/promotion;
4. benchmark/test report có điều kiện đo;
5. review được attribution và gắn đúng variant;
6. retailer policy riêng, nhưng để scope policy thay vì gắn product-specific.

Không cần chờ vector DB hoặc frontend để bắt đầu. JSONL clean text + manifest + provenance là đủ để AI nối vào ingestion hiện tại, benchmark lexical trước, rồi mới cân nhắc embedding/vector store. Gemini embeddings hiện là opt-in và có chi phí; không tự gọi cho toàn bộ batch khi chưa pass quality gate.

## 11. Kết luận gửi DE

DE được phép tiếp tục thu thập dữ liệu tài liệu mở rộng cho RAG và bàn giao các batch theo contract trên. AI sẽ dùng các batch quarantine để kiểm tra mapping, text fidelity, scope, provenance và retrieval quality; sau khi một batch đạt gate mới promote sang curated/chunked/embedded/active.

Ưu tiên batch đầu tiên là **manual + official datasheet + compatibility/upgrade**, sau đó là **warranty đã tách claim/policy/promotion**. Review và benchmark có thể lấy song song nhưng phải giữ attribution, variant và điều kiện đo.

Đề nghị DE gửi batch tiếp theo kèm manifest, reconciliation, duplicate report, mapping report, license report và quality sample. Chưa cần chờ AI hoàn thiện vector DB; chỉ cần giữ raw text, identity, scope và lineage đủ tốt để pipeline RAG có thể kiểm chứng và thay index về sau.

```text
APPROVED:
- document collection
- normalized JSON/JSONL export
- quarantined ingestion
- AI quality review and benchmark

NOT YET APPROVED:
- active retrieval
- production chunking/embedding for the whole batch
- treating retailer policy/promotion as product warranty
- using document text as replacement for catalog facts
```
