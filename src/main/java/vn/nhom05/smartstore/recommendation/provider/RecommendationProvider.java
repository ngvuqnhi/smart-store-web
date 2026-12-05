package vn.nhom05.smartstore.recommendation.provider;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import vn.nhom05.smartstore.product.dto.Offer;

/** Nguồn đề xuất; đổi triển khai (ví dụ dịch vụ AI) mà không phải sửa service. */
public interface RecommendationProvider {
    record Input(String categoryId, BigDecimal maxBudget, String needsText, Map<String, String> preferences) {}

    record Result(Offer offer, BigDecimal score, String reason) {}

    List<Result> recommend(Input input);

    String modelVersion();
}
