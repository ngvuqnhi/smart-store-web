package vn.nhom05.smartstore.recommendation.dto;

import java.util.List;
import java.util.UUID;

public record RecommendationResponse(
        UUID requestId, String status, String modelVersion, boolean personalized, List<RecommendationItem> items) {}
