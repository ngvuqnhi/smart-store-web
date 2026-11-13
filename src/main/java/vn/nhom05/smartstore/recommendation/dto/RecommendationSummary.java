package vn.nhom05.smartstore.recommendation.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Một lần yêu cầu đề xuất trong lịch sử tài khoản (khóa JSON snake_case như account.js đang đọc). */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record RecommendationSummary(
        UUID id,
        String categoryId,
        String categoryName,
        BigDecimal maxBudget,
        String needsText,
        boolean personalized,
        String status,
        Instant requestedAt,
        long itemCount) {}
