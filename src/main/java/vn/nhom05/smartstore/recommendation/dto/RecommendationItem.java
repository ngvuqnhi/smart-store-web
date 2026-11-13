package vn.nhom05.smartstore.recommendation.dto;

import java.math.BigDecimal;
import java.util.UUID;

/** Một kết quả đề xuất kèm tên để trang đề xuất hiển thị thẻ dễ đọc thay cho mã. */
public record RecommendationItem(
        UUID offerId,
        String productId,
        String productName,
        UUID variantId,
        String variantName,
        String supplierId,
        String supplierName,
        int position,
        BigDecimal score,
        String reason,
        BigDecimal priceSnapshot) {}
