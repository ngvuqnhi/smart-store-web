# Phản hồi Team AI — RAG retailer evidence progress

## 1. Làm rõ vai trò DE và AI

DE đang làm đúng phần **data pipeline**:

```text
raw evidence
→ extraction/normalization
→ scope/mapping quality reports
→ curated candidate batch
→ license gate
→ deterministic chunking
→ lexical benchmark
→ embedding pilot/vector serialization
```

AI/Agent chịu trách nhiệm phần **retrieval integration và acceptance**:

```text
chunk/vector artifact
→ document/chunk repository
→ filter theo product/category/scope/status
→ lexical/vector/hybrid retrieval
→ evidence ownership/provenance validation
→ Agent inspect/compare/fact-check
→ benchmark độc lập
→ activation decision
```

Vì vậy, không có mâu thuẫn khi DE nói đã chunking/embedding pilot. DE đã tạo artifact phục vụ RAG. Tuy nhiên artifact đó chưa đồng nghĩa Agent đã tích hợp, chưa có vector store production và chưa active retrieval.

## 2. Decision

```text
Decision: PARTIAL_APPROVAL_FOR_PILOT_AND_INTEGRATION
```

Cho phép:

- tiếp nhận 4.552 licensed candidate records;
- dùng 4.552 deterministic chunks để phát triển adapter/repository;
- chấp nhận `tfidf_local_v1` làm **technical baseline**;
- tiếp tục benchmark lexical và embedding pilot trong quarantine/pilot environment;
- chuẩn bị hybrid retrieval và contract tests.

Chưa cho phép:

- active production retrieval;
- tạo vector store production;
- xem hit@1 0.96/0.955 là semantic quality đã được chứng minh;
- đưa warranty hoặc quarantine records vào corpus product evidence;
- dùng title-derived self-retrieval benchmark làm acceptance cuối.

## 3. Kiểm tra artifact hiện tại

Các số liệu chính nhất quán về mặt pipeline:

```text
curated candidates: 4,552
chunks: 4,552
chunk/document: 1
lexical queries: 200
lexical hit@1: 0.96
embedding pilot vectors: 200
tfidf hit@1: 0.955
vector store: false
activation_status: not_activated
```

Deterministic chunking 1 document → 1 chunk là phù hợp cho pilot spec-sheet ngắn, vì giữ nguyên text và provenance. Tuy nhiên đây chưa phải thiết kế chunking đã được chứng minh cho manual/HDSD hoặc tài liệu dài. Khi ingest tài liệu dài, cần parent-child chunks, section/title metadata, offsets và không cắt điều kiện đo/phủ định/warranty scope.

Có một **metadata inconsistency cần DE sửa trước khi activation review**:

- `RAG_PROGRESS_REPORT_FOR_AI_REVIEW.md` nói license approved;
- `licensed-chunks-v1/manifest.json` nói `license_status=approved` và các operation được phép;
- nhưng `licensed-chunks-v1/README.md` vẫn ghi license pending;
- `licensed-chunks-v1/manifest.json` có `license_approval_reference=null`;
- `approved_for_embedding=0` và `approved_for_active_retrieval=0` vẫn đúng.

Đề nghị DE phát hành một license manifest canonical có reference, timestamp, domains và permitted operations; mọi README/manifest phải dùng cùng trạng thái. Không nên vừa ghi `approved` vừa ghi `pending` trong cùng package.

## 4. Đánh giá benchmark hiện tại

### Lexical benchmark

`hit@1=0.96`, `hit@3=1.00`, `hit@5=1.00` là kết quả tốt cho **title-derived sanity check**. Nhưng query gần như chính là title của document đích, nên có nguy cơ leakage và không đo đúng truy vấn người dùng.

### TF-IDF pilot

`tfidf_local_v1` có thể chấp nhận làm technical baseline vì:

- deterministic;
- chạy local, reproducible;
- không có chi phí API;
- dễ debug vocabulary/vector/cosine;
- thích hợp làm baseline để so sánh lexical, embedding model khác và hybrid ranker.

Không chấp nhận nó như semantic embedding production. `hit@1=0.955` trên 200 self-retrieval queries chỉ chứng minh pipeline serialization/search hoạt động ở pilot subset. Một lỗi top-1 hiện đã có trong benchmark (`spec_sheet-860dc...` trả `spec_sheet-773...`), cần giữ làm failure case và phân tích cross-product/category.

## 5. Independent query benchmark cần tạo

Team AI đề nghị DE không tự sinh expected labels từ cùng title ngay trong benchmark. Cần tách corpus/query generation và label review.

Bộ benchmark v1 đề xuất 200 queries, phân tầng:

```text
50 exact-model queries
50 specification/constraint queries
50 category + constraint queries
50 natural Vietnamese user queries
```

Mỗi query cần:

```text
query_id
query_text
expected_product_key
acceptable_document_ids
category
query_type
difficulty
relevant_scope
relevant_fields
negative_products_or_confusers
label_source
```

Một query có thể có nhiều document đúng. Không nên bắt buộc đúng duy nhất một `expected_document_id` nếu nhiều chunks cùng parent hoặc nhiều source hợp lệ. Dùng `acceptable_document_ids`/relevance grades để tránh đánh giá sai.

Các query phải có hard cases: model gần tên, cùng model khác variant, cùng product ở nhiều retailer, query tiếng Việt không dấu, query chỉ nêu thuộc tính, phủ định, “không hỗ trợ”, và warranty/policy scope.

## 6. Target threshold đề xuất cho pilot, chưa phải production gate

Đây là ngưỡng đề xuất để so sánh model trên benchmark độc lập; cần calibration sau khi có labels:

| Metric | Pilot target |
|---|---:|
| Hit@1 | ≥ 0.85 |
| Hit@3 | ≥ 0.95 |
| Hit@5 | ≥ 0.97 |
| MRR | ≥ 0.90 |
| Cross-product error rate | ≤ 1% overall; 0 case nghiêm trọng trên hard cases |
| Wrong-variant rate | ≤ 0.5% |
| Quarantine leakage | 0 |
| Provenance ownership error | 0 |
| Duplicate/template false attribution | ≤ 0.5% |

Không dùng hit@1 một mình để activate. Với tư vấn sản phẩm, **evidence ownership và cross-product error quan trọng hơn một vài điểm hit@1**. Một document đúng category nhưng sai variant là lỗi nghiêm trọng dù lexical/vector score cao.

## 7. Next embedding pilot

Đề nghị pilot kế tiếp chưa chạy toàn bộ 4.552 records. Chọn **500–1.000 chunks**, stratified theo:

- 4 licensed domains;
- category;
- model-token density;
- chunk length;
- hard negative/confuser groups;
- các record đã pass product-specific scope.

So sánh tối thiểu:

```text
lexical/BM25 baseline
TF-IDF local baseline
một neural embedding model duy nhất được chọn rõ version/task
hybrid lexical + vector
```

Không chọn nhiều model cùng lúc nếu chưa có independent benchmark. Nếu dùng Gemini embedding, phải ghi rõ model/version/task, chi phí, cache key, dimension và không gọi API trong test mặc định. Nếu ưu tiên không chi phí, giữ `tfidf_local_v1` làm baseline và thử một local neural embedding trong môi trường riêng khi dependency/benchmark cho phép.

Hybrid nên là hướng mặc định cho Agent vì:

- lexical giữ model number, SKU, port, unit và exact token;
- vector hỗ trợ diễn đạt tự nhiên/paraphrase;
- product/category/scope filter phải chạy trước top-k;
- không để semantic similarity vượt hard identity/provenance filter.

## 8. Chunking và embedding acceptance

Trước khi chunk/embed pilot tiếp theo, cần kiểm tra:

- mỗi chunk có đúng một `parent_document_id`;
- product key/scope/source URL không đổi;
- offsets/hash tái tạo được;
- chunk không cắt mất label/value, phủ định, đơn vị, điều kiện đo hoặc warranty condition;
- quarantine không lọt vào licensed curated corpus;
- không có duplicate chunk ID;
- model/version/task/dimension được ghi trong manifest;
- vector finite, dimension nhất quán và không trộn model;
- query và document dùng đúng task/space theo provider;
- retrieval result revalidate product identity trước khi trả Agent.

Với batch hiện tại, 1 chunk/document là chấp nhận được cho pilot vì text ngắn. Chưa nên kết luận chunking này phù hợp cho HDSD dài.

## 9. Điều kiện activate production retrieval

Chỉ chuyển sang active khi tất cả gate sau đạt:

1. **License gate:** canonical license manifest không mâu thuẫn; domain/operation/reference rõ.
2. **Data gate:** curated batch immutable; mapping uncertain/shared-content/warranty quarantine không lọt vào active index.
3. **Chunk gate:** deterministic reconstruction, parent/provenance/offset/hash pass.
4. **Benchmark gate:** independent query benchmark đạt threshold; có report theo category/domain/query type, không chỉ aggregate.
5. **Safety gate:** cross-product error và wrong-variant error dưới threshold; quarantine leakage = 0; provenance error = 0.
6. **Agent integration gate:** `search_product_documents`/evidence repository lọc đúng product IDs, scope và status; evidence trả về giữ source URL/time/chunk parent.
7. **Grounding gate:** Agent không dùng RAG để thay price/stock/hard constraints; thiếu evidence trả unknown; review/policy được attribution đúng.
8. **Operational gate:** versioned index, rollback, rebuild, freshness/snapshot metadata, monitoring và test khi source/chunk/index thay đổi.

Activation nên là một thay đổi explicit:

```text
retrieval_status: quarantined → active
activation_status: not_activated → activated
index_version: <immutable-version>
activated_at: <UTC>
activated_by: <owner/approval-reference>
```

## 10. Kết luận gửi DE

```text
APPROVED_FOR_PILOT_AND_AI_INTEGRATION:
- 4,552 licensed candidate documents
- deterministic chunks
- tfidf_local_v1 technical baseline
- lexical/vector pilot in quarantine

NOT_APPROVED:
- production vector store
- active retrieval
- production embedding release
- warranty evidence activation
```

DE đã làm phần chunking và embedding pilot đúng vai trò data/RAG pipeline. Bước tiếp theo không phải chờ DE “làm RAG thay AI”, mà là AI/Agent tiếp nhận artifacts qua document repository, chạy independent query benchmark, kiểm tra evidence ownership và tích hợp hybrid retrieval vào tool flow. Hai bên cần chốt canonical license manifest trước khi gọi là licensed production candidate.
