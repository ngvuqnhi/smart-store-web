package vn.nhom05.smartstore.recommendation.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Một yêu cầu đề xuất đã lưu và các kết quả của nó (khóa JSON snake_case như account.js đang đọc). */
public record RecommendationDetail(Request request, List<Item> items) {
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Request(
            UUID id,
            String categoryId,
            BigDecimal maxBudget,
            String needsText,
            boolean personalized,
            String status,
            Instant requestedAt) {}

    /** productName/supplierName null khi listing đã bị pipeline xóa; price_snapshot vẫn giữ giá lúc đề xuất. */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Item(
            UUID requestId,
            String offerId,
            int position,
            BigDecimal score,
            String reason,
            BigDecimal priceSnapshot,
            String productId,
            String supplierId,
            String productName,
            String supplierName) {}
}
