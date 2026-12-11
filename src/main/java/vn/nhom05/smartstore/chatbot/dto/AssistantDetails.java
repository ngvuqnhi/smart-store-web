package vn.nhom05.smartstore.chatbot.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Phần đi kèm câu trả lời của trợ lý AI: các bước đã làm và sản phẩm được gợi ý. Lưu ở cột
 * {@code app.chat_messages.details} (V9), không gồm khoá Gold của AI.
 */
public record AssistantDetails(String status, List<String> steps, List<SuggestedProduct> products) {
    public AssistantDetails {
        steps = steps == null ? List.of() : List.copyOf(steps);
        products = products == null ? List.of() : List.copyOf(products);
    }

    /** Gắn mã sản phẩm, mã tin đăng của web theo bảng gold_key → mã web; sản phẩm không tìm thấy giữ mã null. */
    public AssistantDetails withCatalogIds(Map<String, String> productIds, Map<String, String> offerIds) {
        return new AssistantDetails(
                status,
                steps,
                products.stream()
                        .map(p -> p.withCatalogIds(
                                p.aiProductId() == null ? null : productIds.get(p.aiProductId()),
                                p.aiListingId() == null ? null : offerIds.get(p.aiListingId())))
                        .toList());
    }

    /**
     * Sản phẩm AI gợi ý, lấy từ bảng có cấu trúc của AI chứ không đọc từ câu trả lời. {@code aiProductId},
     * {@code aiListingId} là khoá Gold (sha256) của AI, chỉ dùng để tra {@code gold_key}, không gửi xuống trình duyệt;
     * {@code productId}, {@code offerId} là mã của web để mở trang sản phẩm, lưu yêu thích, thêm vào giỏ.
     */
    public record SuggestedProduct(
            String name,
            String brand,
            BigDecimal price,
            String availability,
            List<String> specs,
            String reason,
            List<String> limitations,
            @JsonIgnore String aiProductId,
            @JsonIgnore String aiListingId,
            String productId,
            String offerId) {
        public SuggestedProduct {
            specs = specs == null ? List.of() : List.copyOf(specs);
            limitations = limitations == null ? List.of() : List.copyOf(limitations);
        }

        public SuggestedProduct(
                String name,
                String brand,
                BigDecimal price,
                String availability,
                List<String> specs,
                String reason,
                List<String> limitations) {
            this(name, brand, price, availability, specs, reason, limitations, null, null, null, null);
        }

        SuggestedProduct withCatalogIds(String productId, String offerId) {
            return new SuggestedProduct(
                    name,
                    brand,
                    price,
                    availability,
                    specs,
                    reason,
                    limitations,
                    aiProductId,
                    aiListingId,
                    productId,
                    offerId);
        }
    }
}
