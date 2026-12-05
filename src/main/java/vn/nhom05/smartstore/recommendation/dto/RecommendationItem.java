package vn.nhom05.smartstore.recommendation.dto;

import java.math.BigDecimal;

public record RecommendationItem(
        String offerId,
        String productId,
        String productName,
        String supplierId,
        String supplierName,
        int position,
        BigDecimal score,
        String reason,
        BigDecimal priceSnapshot) {}
