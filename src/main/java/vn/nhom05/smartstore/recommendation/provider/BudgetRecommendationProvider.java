package vn.nhom05.smartstore.recommendation.provider;

import org.springframework.stereotype.Component;
import vn.nhom05.smartstore.product.service.CatalogService;

/**
 * Đề xuất theo bộ lọc, dùng khi chưa cấu hình AI hoặc AI không trả lời được: chào bán còn hàng theo danh mục, ngân
 * sách và bộ lọc, mỗi model một kết quả, ưu tiên sản phẩm dùng tốt ngân sách và có nhiều nhà bán. Không chọn danh mục
 * thì thử nhận danh mục từ câu nhu cầu ("laptop cho sinh viên" → Laptop); ngoài ra không diễn giải nhu cầu tự do.
 */
@Component
public class BudgetRecommendationProvider implements RecommendationProvider {
    static final String MODEL_VERSION = "budget-filter-v2";
    static final String STATUS = "FALLBACK";
    private static final int LIMIT = 10;
    private static final String REASON =
            "Còn hàng, khớp danh mục, ngân sách và bộ lọc; ưu tiên mẫu có nhiều nhà bán và giá từ 60% ngân sách trở lên. Gợi ý theo bộ lọc, chưa dùng AI.";

    private final CatalogService catalog;

    public BudgetRecommendationProvider(CatalogService catalog) {
        this.catalog = catalog;
    }

    @Override
    public Outcome recommend(Input input) {
        String category = input.categoryId() != null ? input.categoryId() : catalog.categoryIn(input.needsText());
        String note = input.categoryId() == null && category != null
                ? "Đã lọc theo danh mục " + catalog.categoryName(category) + " nhận ra từ nhu cầu của bạn."
                : null;
        var results = catalog.recommendable(category, input.maxBudget(), input.preferences(), LIMIT).stream()
                .map(offer -> new Result(offer, null, REASON))
                .toList();
        return new Outcome(STATUS, MODEL_VERSION, false, note, results);
    }
}
