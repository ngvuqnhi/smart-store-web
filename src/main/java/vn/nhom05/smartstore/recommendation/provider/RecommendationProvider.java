package vn.nhom05.smartstore.recommendation.provider;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import vn.nhom05.smartstore.product.dto.Offer;

/**
 * Nguồn đề xuất. Khi nối API AI, viết một lớp mới implements interface này (và bỏ @Component ở lớp cũ);
 * controller, service, database và giao diện không phải đổi.
 */
public interface RecommendationProvider {
    record Input(String categoryId, BigDecimal maxBudget, String needsText, Map<String, String> preferences) {}

    /** score: 0–100 hoặc null nếu provider không chấm điểm. */
    record Result(Offer offer, BigDecimal score, String reason) {}

    List<Result> recommend(Input input);

    String modelVersion();
}
