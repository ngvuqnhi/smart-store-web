# Agent Refactor Context

## Mục tiêu

Xây chatbot Agent tư vấn sản phẩm CNTT thực tế, có thể hiểu hội thoại nhiều lượt, tìm/tra cứu/so sánh sản phẩm, đọc tài liệu và giải thích trade-off. Phạm vi là tư vấn sản phẩm, không phải tư vấn giải pháp, build PC, bundle hoặc compatibility solver.

## Kiến trúc mục tiêu

```text
User
  -> Shopping Agent (một LangGraph agent)
  -> business tools
  -> structured deliberation
  -> deterministic + LLM-assisted fact-check
  -> final answer/cards/citations
```

Business tools mục tiêu:

- `update_requirements`: cập nhật state hội thoại.
- `search_products`: tìm candidate pool theo hard constraints, soft intents và category.
- `get_product_details`: đọc facts và tùy chọn evidence.
- `compare_products`: so sánh 2–3 sản phẩm deterministic.
- `get_offers`: đọc giá, retailer, stock, URL và freshness.
- `search_product_documents`: tìm manual/spec/review/warranty có provenance.

Implementation hiện tại có thể giữ tên nội bộ cũ (`discover_products`, `inspect_products`) trong giai đoạn đầu; không đổi tên hàng loạt nếu chưa có facade/contract và test.

## Source of truth

- Catalog/offer/attribute/stock/price/snapshot: serving DB qua `GoldPgRepository`.
- Document evidence: document repository được mapping chính xác tới product; tài liệu chưa xác minh phải quarantine.
- LLM: hiểu ngôn ngữ, chọn tool, tổng hợp và diễn đạt; không tự tạo giá, stock, ID, hard constraint hoặc provenance.
- RRF/retrieval score: chỉ là độ liên quan truy xuất, không phải xác suất phù hợp.

## Nguyên tắc không được phá

1. Hard constraints do code áp dụng; không tự nới điều kiện.
2. Soft intents không tự biến thành hard filters.
3. Yêu cầu hiện tại ưu tiên lịch sử suy ra.
4. Product ID phải thuộc candidate pool hoặc được resolve qua contract rõ ràng.
5. Giá/thông số/stock lấy từ catalog/offers; không lấy từ free-text model.
6. Thiếu evidence là unknown, không đồng nghĩa sản phẩm không phù hợp.
7. Evidence phải đúng product/document và giữ provenance.
8. Review là claim của nguồn, không biến thành catalog fact.
9. Không trộn fixture catalog với document/data thật.
10. Không gọi API có phí trong test mặc định.
11. Không chạy writer/full rebuild lên Neon dùng chung; smoke chỉ dùng `ai_readonly`.
12. Giữ các thay đổi chưa commit; kiểm tra `git status` và `git diff` trước khi sửa.

## Trạng thái hiện tại

Đã có: một LangGraph agent, requirements nhiều lượt, discovery, inspection/evidence local, Gemini embeddings opt-in, `compare_products`, rationale fields, FastAPI/SQLite, Gold export -> serving DB -> `GoldPgRepository`, category/filter registry data-driven. Serving DB Neon đã có dữ liệu full và read-only smoke đã được xác nhận theo handoff.

Chưa hoàn tất: public business-tool contract, `get_offers` riêng, document read model thật trong Neon, structured deliberation độc lập, fact-check claim đầy đủ, promotion contract, benchmark end-to-end.

## Cách làm việc

Mỗi phase phải có: phạm vi nhỏ, file dự kiến, test, acceptance criteria và báo cáo phần chưa chạy. Không rewrite toàn bộ, không thêm multi-agent/vector DB/personalization/bundle solver nếu chưa có benchmark và quyết định riêng.
