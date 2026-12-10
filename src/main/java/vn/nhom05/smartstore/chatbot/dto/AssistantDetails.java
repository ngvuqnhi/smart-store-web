package vn.nhom05.smartstore.chatbot.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Phần đi kèm câu trả lời của trợ lý AI: các bước đã làm và sản phẩm được gợi ý. Chỉ giữ tạm trong bộ nhớ, chưa lưu
 * database.
 */
public record AssistantDetails(String status, List<String> steps, List<SuggestedProduct> products) {
    public AssistantDetails {
        steps = steps == null ? List.of() : List.copyOf(steps);
        products = products == null ? List.of() : List.copyOf(products);
    }

    /** Sản phẩm AI gợi ý, lấy từ bảng có cấu trúc của AI chứ không đọc từ câu trả lời. */
    public record SuggestedProduct(
            String name,
            String brand,
            BigDecimal price,
            String availability,
            List<String> specs,
            String reason,
            List<String> limitations) {
        public SuggestedProduct {
            specs = specs == null ? List.of() : List.copyOf(specs);
            limitations = limitations == null ? List.of() : List.copyOf(limitations);
        }
    }
}
