package vn.nhom05.smartstore.recommendation.dto;

import java.util.List;
import java.util.UUID;

/** {@code note}: một câu giải thích ngắn hiện trên kết quả (AI tóm tắt, hoặc vì sao dùng bộ lọc); có thể null. */
public record RecommendationResponse(
        UUID requestId,
        String status,
        String modelVersion,
        boolean personalized,
        String note,
        List<RecommendationItem> items) {}
