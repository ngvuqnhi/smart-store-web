package vn.nhom05.smartstore.recommendation.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.product.service.CatalogService;
import vn.nhom05.smartstore.recommendation.dto.RecommendationDetail;
import vn.nhom05.smartstore.recommendation.dto.RecommendationItem;
import vn.nhom05.smartstore.recommendation.dto.RecommendationRequest;
import vn.nhom05.smartstore.recommendation.dto.RecommendationResponse;
import vn.nhom05.smartstore.recommendation.dto.RecommendationSummary;
import vn.nhom05.smartstore.recommendation.provider.RecommendationProvider;
import vn.nhom05.smartstore.recommendation.provider.RecommendationProvider.Input;
import vn.nhom05.smartstore.recommendation.provider.RecommendationProvider.Result;
import vn.nhom05.smartstore.recommendation.repository.RecommendationRepository;

/** Tạo đề xuất qua provider rồi lưu yêu cầu và kết quả để xem lại trong lịch sử. */
@Service
public class RecommendationService {
    private static final Set<String> FILTERS = Set.of("brand", "ram", "storage");
    // Provider hiện tại là bộ lọc, chưa cá nhân hóa; schema đã dành sẵn SUCCESS/FAILED cho provider AI.
    private static final String STATUS = "FALLBACK";
    private static final int HISTORY_LIMIT = 100;

    private final RecommendationRepository recommendations;
    private final RecommendationProvider provider;
    private final CatalogService catalog;
    private final TransactionTemplate transaction;

    public RecommendationService(
            RecommendationRepository recommendations,
            RecommendationProvider provider,
            CatalogService catalog,
            TransactionTemplate transaction) {
        this.recommendations = recommendations;
        this.provider = provider;
        this.catalog = catalog;
        this.transaction = transaction;
    }

    public RecommendationResponse create(UUID userId, String sessionKey, RecommendationRequest request) {
        var input = new Input(
                request.categoryId(),
                request.maxBudget(),
                request.needsText(),
                request.preferences() == null ? Map.of() : request.preferences());
        if (!FILTERS.containsAll(input.preferences().keySet()))
            throw ApiException.invalid("Bộ lọc chỉ hỗ trợ brand, ram, storage.");
        if (input.preferences().values().stream().anyMatch(v -> v == null || v.length() > 120))
            throw ApiException.invalid("Giá trị bộ lọc không hợp lệ.");
        // Gọi provider ngoài transaction: khi nối API AI thật, thời gian chờ không giữ kết nối database.
        List<Result> results = provider.recommend(input);
        return transaction.execute(status -> save(userId, sessionKey, input, results));
    }

    private RecommendationResponse save(UUID userId, String sessionKey, Input input, List<Result> results) {
        UUID id = UUID.randomUUID();
        recommendations.saveRequest(id, userId, sessionKey, input, false, provider.modelVersion(), STATUS);
        List<RecommendationItem> items = new ArrayList<>();
        int position = 0;
        for (var result : results) {
            var offer = result.offer();
            position++;
            recommendations.saveResult(id, offer.id(), position, result.score(), result.reason(), offer.price());
            items.add(new RecommendationItem(
                    offer.id(),
                    offer.productId(),
                    catalog.productName(offer.productId()),
                    offer.supplierId(),
                    offer.supplierName(),
                    position,
                    result.score(),
                    result.reason(),
                    offer.price()));
        }
        return new RecommendationResponse(id, STATUS, provider.modelVersion(), false, items);
    }

    /** Lịch sử kèm tên danh mục tiếng Việt để trang cá nhân tóm tắt từng lần yêu cầu. */
    public List<RecommendationSummary> history(UUID userId) {
        return recommendations.history(userId, HISTORY_LIMIT).stream()
                .map(s -> new RecommendationSummary(
                        s.id(),
                        s.categoryId(),
                        catalog.categoryName(s.categoryId()),
                        s.maxBudget(),
                        s.needsText(),
                        s.personalized(),
                        s.status(),
                        s.requestedAt(),
                        s.itemCount()))
                .toList();
    }

    public RecommendationDetail detail(UUID id, UUID userId) {
        var request = recommendations.findRequest(id, userId).orElseThrow(ApiException::missing);
        return new RecommendationDetail(request, recommendations.items(id));
    }
}
