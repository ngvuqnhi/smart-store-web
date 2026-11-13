package vn.nhom05.smartstore.recommendation.provider;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Component;
import vn.nhom05.smartstore.product.service.CatalogService;

/** Đề xuất bằng bộ lọc: còn hàng, đúng danh mục/bộ lọc, trong ngân sách, rẻ trước. Chưa dùng AI. */
@Component
public class BudgetRecommendationProvider implements RecommendationProvider {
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
        List<Result> results = new ArrayList<>();
        for (var p : catalog.products()) {
            if (input.categoryId() != null && !p.categoryId().equals(input.categoryId())) continue;
            if (input.preferences().containsKey("brand")
                    && !input.preferences().get("brand").equalsIgnoreCase(p.brand())) continue;
            for (var v : p.variants()) {
                if (input.preferences().entrySet().stream()
                        .filter(e -> !e.getKey().equals("brand"))
                        .anyMatch(e -> !e.getValue()
                                .equalsIgnoreCase(String.valueOf(v.specs().get(e.getKey()))))) continue;
                for (var o : catalog.offers(v.id()))
                    if (o.available() && (input.maxBudget() == null || o.price().compareTo(input.maxBudget()) <= 0))
                        results.add(new Result(
                                o,
                                null,
                                "Còn hàng và đáp ứng bộ lọc/ngân sách; chưa dùng AI hoặc diễn giải nhu cầu tự do."));
            }
        }
        return results.stream()
                .sorted(Comparator.comparing((Result r) -> r.offer().price())
                        .thenComparing(r -> r.offer().id()))
                .limit(10)
                .toList();
    }
}
