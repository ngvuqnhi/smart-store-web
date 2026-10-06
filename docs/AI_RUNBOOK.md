# AI Implementation Runbook

Trạng thái: **Python AI core đã chạy với mock data; chưa kết nối Lakehouse hoặc WebApp.**

## 1. Những gì đã triển khai

- Hybrid Recommendation System cold-start cho category laptop.
- Rule-based hard filtering theo category, ngân sách, tồn kho, RAM và storage.
- Content-based scoring theo use case: programming, gaming, portability, design.
- Business/data scoring theo độ phù hợp ngân sách, availability, độ đầy đủ và freshness dữ liệu.
- Dynamic ranker: `0.70 × content_score + 0.30 × business_data_score`; Collaborative Filtering chưa kích hoạt và luôn trả `null`.
- Explainability: reasons, trade-offs và data-quality warnings cho từng recommendation.
- `MockCatalogAdapter` tách riêng khỏi ranker để thay bằng Gold-layer adapter sau khi có data contract.

## 2. Source files

| File | Vai trò |
| --- | --- |
| `src/smart_store_ai/models.py` | Request, candidate, result và use-case models. |
| `src/smart_store_ai/mock_catalog.py` | Mock laptop candidates và mock data-quality/freshness. |
| `src/smart_store_ai/hybrid_recommender.py` | Hard filter, scoring, rank, explanations. |
| `tests/test_hybrid_recommender.py` | Unit tests cho behavior cold-start. |
| `docs/AI_DATA_CONTRACT_REQUIREMENTS.md` | Danh sách dữ liệu cần chốt với Data Engineer. |

## 3. Lệnh đã chạy

Chạy từ root repository:

```bash
PYTHONPATH=src python3 -m unittest discover -s tests -v
```

Kết quả gần nhất: **4 tests passed, 0 failures**.

Các scenario được kiểm tra:

1. Hard constraints loại sản phẩm vượt ngân sách trước khi scoring.
2. Request programming nhận content-based score và explanation tương ứng.
3. Candidate có dữ liệu thiếu/cũ vẫn có thể xuất hiện nhưng nhận warnings.
4. Không có candidate khi RAM/storage hard constraint không được đáp ứng.

## 4. Những gì chưa chạy hoặc chưa triển khai

- Chưa đọc Gold data thật; toàn bộ input hiện là mock.
- Chưa có API/server. Java API/WebApp sẽ gọi AI theo contract được chốt sau.
- Chưa có benchmark/evaluation trên ground-truth labels.
- Chưa có Collaborative Filtering, LLM intent extraction hoặc RAG.
- Chưa có Docker/CI/CD/model registry vì chưa chốt integration và deployment.

## 5. Bước tiếp theo sau buổi họp data contract

1. Viết `GoldCatalogAdapter` ánh xạ snapshot/view của DE sang `ProductCandidate`.
2. Thêm schema validation và contract tests với sample snapshot do DE cung cấp.
3. Chốt category/feature mapping và hiệu chỉnh scoring weights bằng scenario labels.
4. Tạo request/response schema để Java API layer tích hợp.
5. Đánh giá offline trước khi dùng điểm trong giao diện thật.
