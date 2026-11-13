package vn.nhom05.smartstore.recommendation.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.Map;

/** preferences chỉ nhận brand, ram, storage (kiểm tra ở service). */
public record RecommendationRequest(
        @Size(max = 40) String categoryId,
        @DecimalMin("0") @Digits(integer = 17, fraction = 2) BigDecimal maxBudget,
        @Size(max = 2000) String needsText,
        @Size(max = 3) Map<String, String> preferences) {}
