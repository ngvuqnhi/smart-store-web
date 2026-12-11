package vn.nhom05.smartstore.recommendation.provider;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import vn.nhom05.smartstore.product.dto.Offer;

/** Nguồn đề xuất; đổi triển khai (ví dụ dịch vụ AI) mà không phải sửa service. */
public interface RecommendationProvider {
    /** {@code subjectId} là mã tài khoản (null với khách) để AI đọc hồ sơ sở thích; bộ lọc không dùng tới. */
    record Input(
            UUID subjectId,
            String categoryId,
            BigDecimal maxBudget,
            String needsText,
            Map<String, String> preferences) {}

    record Result(Offer offer, BigDecimal score, String reason) {}

    /**
     * Kết quả một lần đề xuất. {@code status}: {@code SUCCESS} khi trợ lý AI chọn sản phẩm, {@code FALLBACK} khi lọc theo
     * điều kiện. {@code note} là một câu ngắn hiện trên kết quả (có thể null), không lưu database.
     */
    record Outcome(String status, String modelVersion, boolean personalized, String note, List<Result> results) {
        public Outcome {
            results = results == null ? List.of() : List.copyOf(results);
        }

        public Outcome withNote(String note) {
            return new Outcome(status, modelVersion, personalized, note, results);
        }
    }

    Outcome recommend(Input input);
}
