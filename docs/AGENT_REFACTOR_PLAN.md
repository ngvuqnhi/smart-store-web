# Agent Refactor Plan

## Phase 0 — Baseline (đã cần làm trước sửa source)

- Ghi nhận git status/diff.
- Chạy full offline test bằng Python local.
- Chạy Neon read-only smoke nếu môi trường có `ai_readonly`.
- Inventory graph, schemas, tools và repository.

Gate: biết test nào pass/skip; không nhầm fixture với Neon.

## Phase 1 — Contract và facade

- Giữ implementation hiện tại.
- Chốt schema/contract trong `AGENT_TOOL_CONTRACT.md`.
- Tạo facade/service mỏng nếu cần để Agent dùng business names.
- Không đổi behavior requirements/pool/evidence.

Gate: test cũ xanh; Agent vẫn chạy fixture và Gold repository.

## Phase 2 — `get_offers`

- Đọc `catalog_offer` read-only.
- Trả price/currency/retailer/stock/availability/URL/observed time khi có.
- Thêm schema, graph wiring, unit tests và Neon read-only test.

Gate: không nhầm missing price với valid price; phân biệt stock states; không writer.

## Phase 3 — Comparison và deliberation

- Giữ `compare_products` deterministic.
- Tách `DeliberationResult`: matched facts, trade-offs, unknowns, evidence used.
- Fact-check deterministic trước final response.

Gate: sai product/value/constraint/evidence bị reject hoặc chuyển unknown.

## Phase 4 — Document/RAG thật

- DE duyệt document contract/license/mapping.
- Ingest với identity mapping và quarantine.
- Nối read model document vào repository.
- Benchmark lexical trước khi cân nhắc vector DB.

Gate: evidence đúng product, source URL/hash/time đầy đủ, quarantined không retrieve.

## Phase 5 — End-to-end evaluation

- Tạo 30–50 scenario độc lập trên data thật.
- Đo hard-constraint violation, candidate recall, comparison accuracy, offer accuracy, grounded claims, evidence ownership, clarification, freshness, latency/cost.

Gate: báo cáo baseline và failure cases; không kết luận production-ready chỉ từ unit tests.

## Quy tắc cho từng task Claude Code

Đọc context và contract trước; chỉ sửa phase được giao; không reset/discard thay đổi; không đọc secrets; không gọi API có phí mặc định; không writer lên Neon; chạy test liên quan và báo rõ test chưa chạy; không tự thêm multi-agent/vector DB/personalization.
