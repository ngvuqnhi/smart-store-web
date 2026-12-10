package vn.nhom05.smartstore.recommendation.provider;

import java.util.List;
import org.springframework.stereotype.Component;
import vn.nhom05.smartstore.product.service.CatalogService;

/** Đề xuất tạm khi chưa có AI: chào bán còn hàng, rẻ nhất trước, theo danh mục, ngân sách và bộ lọc. */
@Component
public class BudgetRecommendationProvider implements RecommendationProvider {
    private static final int LIMIT = 10;

    private final CatalogService catalog;

    public BudgetRecommendationProvider(CatalogService catalog) {
        this.catalog = catalog;
    }

    @Override
    public String modelVersion() {
        return "budget-filter-v1";
    }

    @Override
    public List<Result> recommend(Input input) {
        return catalog.recommendable(input.categoryId(), input.maxBudget(), input.preferences(), LIMIT).stream()
                .map(offer -> new Result(
                        offer,
                        null,
                        "Còn hàng và đáp ứng bộ lọc/ngân sách; chưa dùng AI hoặc diễn giải nhu cầu tự do."))
                .toList();
    }
}
