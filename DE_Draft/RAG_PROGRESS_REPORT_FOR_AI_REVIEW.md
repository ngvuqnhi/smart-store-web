# RAG Progress Report for Team AI Review

**Status:** Ready for AI review  
**Scope:** Retailer product-evidence RAG pipeline  
**Current state:** Licensed pilot completed; active retrieval is not activated  
**Report date:** 2026-11-29

## 1. Executive summary

The DE pipeline has progressed from raw retailer evidence through deterministic extraction, quality revision, AI record-level review, licensed candidate promotion, deterministic chunking, lexical benchmarking, and a 200-record local TF-IDF vectorization pilot.

The current result is **not yet a production retrieval release**. The licensed data is technically eligible for RAG operations, but all current outputs remain explicitly quarantine/pilot-only and `activation_status=not_activated`. No production vector store or active retrieval endpoint has been created.

The main request to Team AI is to review the real output artifacts listed in this report, confirm the interpretation of the pilot results, and provide the acceptance criteria for an independent query benchmark and the next embedding pilot.

## 2. End-to-end context and completed work

### 2.1 Initial evidence and quality work

The pipeline started with retailer product-page evidence containing spec and warranty material. Earlier review identified mapping uncertainty, shared-content contamination/template risk, and warranty scope ambiguity. The following quality work was completed:

- deterministic HTML extraction and normalized text/hash generation;
- exact warranty source-row re-extraction from immutable raw HTML;
- deterministic title/URL model-token mapping checks;
- duplicate-content grouping and shared-content scope classification;
- record-level AI review of Revision 2;
- fail-closed handling for unresolved shared content, policy text, promotions, and uncertain mappings.

### 2.2 AI Revision 2 review

Team AI returned `PARTIAL_APPROVAL` for Revision 2:

| Decision | Count |
|---|---:|
| Curated candidates | 4,552 |
| Quarantine | 1,181 |
| Total reviewed | 5,733 |

The 4,552 curated candidates are spec-sheet records with product scope. Warranty records were not promoted:

- 53 retailer-policy records;
- 13 provisional product-claim records;
- 6 insufficient-evidence records;
- 1 promotion/campaign record.

### 2.3 Licensed candidate batch

The user confirmed that the data is permitted for RAG deployment. DE recorded that confirmation in a separate approval manifest and created a new immutable licensed candidate batch.

Licensed domains:

- `www.phucanh.vn` — 3,284 records;
- `cellphones.com.vn` — 626 records;
- `thuancomputer.com` — 493 records;
- `hoanghamobile.com` — 149 records.

Licensed operations recorded as allowed:

```text
store_text
clean_text
chunk
embed
store_vector
cite_source
display_excerpt
```

Important: licensing approval does not automatically activate retrieval. The licensed batch remains quarantine-only.

### 2.4 Deterministic chunking

A licensed chunk batch was generated with deterministic line/fact grouping:

- 4,552 input documents;
- 4,552 chunks;
- overlap 0;
- all chunks preserve document/product/source provenance;
- all chunks remain `retrieval_status=quarantined`;
- no vector database was created.

### 2.5 Lexical benchmark

A standard-library BM25-style lexical benchmark was run over the licensed chunk corpus:

| Metric | Result |
|---|---:|
| Queries | 200 |
| Indexed chunks | 4,552 |
| Hit@1 | 0.96 |
| Hit@3 | 1.00 |
| Hit@5 | 1.00 |

This is a title-derived sanity benchmark, not an independent production relevance evaluation.

### 2.6 Embedding/vectorization pilot

A separate subset of 200 licensed chunks was vectorized locally using a deterministic sparse TF-IDF implementation:

| Field | Result |
|---|---|
| Pilot records | 200 |
| Model | `tfidf_local_v1` |
| Vocabulary dimension | 3,060 |
| Hit@1 | 0.955 |
| Hit@3 | 1.00 |
| Hit@5 | 1.00 |
| Vector store | Not created |
| Active retrieval | Not activated |

This confirms that local vectorization, sparse-vector serialization, provenance, and cosine-similarity lookup work on the pilot subset. It does not establish semantic retrieval quality.

## 3. Current control state

| Control | Current value |
|---|---|
| License status | `approved` for the four listed domains |
| Activation status | `not_activated` |
| Retrieval status | `quarantined` |
| Active retrieval approved | 0 |
| Production vector store | Not created |
| External embedding service | Not used |
| Warranty records promoted | 0 |
| Previous source batches | Immutable |

## 4. Known limitations

1. The lexical and TF-IDF benchmarks use document-title-derived self-retrieval queries.
2. The pilot does not contain independently authored natural-language queries.
3. There are no human relevance labels for the vector benchmark.
4. `tfidf_local_v1` is a technical baseline, not a neural semantic embedding model.
5. The pilot subset contains 200 records and is not a full-category evaluation.
6. The current report does not certify cross-product confusion under realistic user queries.
7. The current output must not be interpreted as production retrieval approval.

## 5. Team AI review requested

Please review the attached real artifacts and provide decisions on:

### A. Pilot interpretation

1. Is the `tfidf_local_v1` implementation acceptable as a technical baseline?
2. Are the provenance fields sufficient for downstream embedding/vector storage?
3. Are the current quarantine and activation controls sufficient?

### B. Independent benchmark design

Please provide or approve an independent query set with:

```text
query_id
query_text
expected_product_key
expected_document_id
category
query_type
 difficulty
```

Recommended minimum:

- 50 exact-model queries;
- 50 specification/constraint queries;
- 50 category plus constraint queries;
- 50 natural Vietnamese user queries.

Please define target thresholds for:

```text
hit@1
hit@3
hit@5
MRR
cross_product_error_rate
duplicate_template_rate
```

### C. Next embedding pilot

Please confirm:

1. the embedding model or provider to evaluate next;
2. whether the next pilot should use 500–1,000 records;
3. whether it should be limited to one domain/category;
4. whether hybrid BM25 + vector retrieval is required;
5. the acceptable cross-product confusion rate;
6. whether citation and display-excerpt operations are approved for the intended user experience.

### D. Activation criteria

Please define the conditions required before changing:

```text
activation_status = not_activated
retrieval_status = quarantined
```

to active production retrieval.

## 6. Real artifacts for review

The following are the actual generated files. They should be sent to Team AI rather than copied into a summary-only folder.

### AI review inputs and decisions

- `D:\REVISION2_REVIEW_SUMMARY.json`
- `D:\revision2_record_review_results.jsonl`
- `D:\revision2_shared_content_review_results.jsonl`
- `D:\revision2_mapping_uncertain_review_results.jsonl`
- `D:\revision2_warranty_review_results.jsonl`

### Quality Revision 2 outputs

- `data/rag_document_crawl/batch=rag-retailer-evidence-revision2-20261129/documents.jsonl`
- `data/rag_document_crawl/batch=rag-retailer-evidence-revision2-20261129/manifest.json`
- `data/rag_document_crawl/batch=rag-retailer-evidence-revision2-20261129/warranty_exact_report.json`
- `data/rag_document_crawl/batch=rag-retailer-evidence-revision2-20261129/duplicate_scope_report.json`
- `data/rag_document_crawl/batch=rag-retailer-evidence-revision2-20261129/mapping_action_report.json`

### Curated candidate output

- `data/rag_document_crawl/batch=rag-retailer-evidence-curated-v1-20261129/documents.jsonl`
- `data/rag_document_crawl/batch=rag-retailer-evidence-curated-v1-20261129/manifest.json`
- `data/rag_document_crawl/batch=rag-retailer-evidence-curated-v1-20261129/reconciliation.json`
- `data/rag_document_crawl/batch=rag-retailer-evidence-curated-v1-20261129/excluded_quarantine.jsonl`

### License approval and licensed candidate

- `rag_document_crawl/license_approval_manifest.json`
- `data/rag_document_crawl/batch=rag-retailer-evidence-licensed-v1-20261129/documents.jsonl`
- `data/rag_document_crawl/batch=rag-retailer-evidence-licensed-v1-20261129/manifest.json`
- `data/rag_document_crawl/batch=rag-retailer-evidence-licensed-v1-20261129/reconciliation.json`

### Licensed chunk and lexical benchmark

- `data/rag_document_crawl/batch=rag-retailer-evidence-licensed-chunks-v1-20261129/chunks.jsonl`
- `data/rag_document_crawl/batch=rag-retailer-evidence-licensed-chunks-v1-20261129/manifest.json`
- `data/rag_document_crawl/batch=rag-retailer-evidence-licensed-chunks-v1-20261129/reconciliation.json`
- `data/rag_document_crawl/batch=rag-retailer-evidence-licensed-chunks-v1-20261129/lexical_benchmark.json`

### Embedding pilot

- `data/rag_document_crawl/batch=rag-retailer-evidence-embedding-pilot-20261129/vectors.jsonl`
- `data/rag_document_crawl/batch=rag-retailer-evidence-embedding-pilot-20261129/vectors.json`
- `data/rag_document_crawl/batch=rag-retailer-evidence-embedding-pilot-20261129/manifest.json`
- `data/rag_document_crawl/batch=rag-retailer-evidence-embedding-pilot-20261129/reconciliation.json`
- `data/rag_document_crawl/batch=rag-retailer-evidence-embedding-pilot-20261129/vector_benchmark.json`

## 7. Suggested message to Team AI

> DE has completed a licensed, quarantine-only RAG pilot. The pipeline includes deterministic extraction, Revision 2 quality review, curated candidate selection, licensed promotion, deterministic chunking, a BM25 lexical sanity benchmark, and a 200-record local TF-IDF vectorization pilot. The actual outputs are attached at the paths listed in Section 6.
>
> Please review the output manifests, reconciliation files, lexical benchmark, vector benchmark, and the original Revision 2 review artifacts. Please confirm the independent query benchmark, target quality thresholds, next embedding model/pilot scope, cross-product error tolerance, and activation criteria. Current outputs remain `retrieval_status=quarantined` and `activation_status=not_activated`; no production vector store or active retrieval endpoint has been created.
