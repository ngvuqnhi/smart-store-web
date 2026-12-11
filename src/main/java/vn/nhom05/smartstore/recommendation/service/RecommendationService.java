package vn.nhom05.smartstore.recommendation.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.common.Paging;
import vn.nhom05.smartstore.product.service.CatalogService;
import vn.nhom05.smartstore.recommendation.dto.RecommendationDetail;
import vn.nhom05.smartstore.recommendation.dto.RecommendationItem;
import vn.nhom05.smartstore.recommendation.dto.RecommendationRequest;
import vn.nhom05.smartstore.recommendation.dto.RecommendationResponse;
import vn.nhom05.smartstore.recommendation.dto.RecommendationSummary;
import vn.nhom05.smartstore.recommendation.provider.RecommendationProvider;
import vn.nhom05.smartstore.recommendation.provider.RecommendationProvider.Input;
import vn.nhom05.smartstore.recommendation.provider.RecommendationProvider.Outcome;
import vn.nhom05.smartstore.recommendation.repository.RecommendationRepository;

@Service
public class RecommendationService {
    private static final Set<String> FILTERS = Set.of("brand", "ram", "storage");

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
                userId,
                request.categoryId(),
                request.maxBudget(),
                request.needsText(),
                request.preferences() == null ? Map.of() : request.preferences());
        if (!FILTERS.containsAll(input.preferences().keySet()))
            throw ApiException.invalid("Bộ lọc chỉ hỗ trợ brand, ram, storage.");
        if (input.preferences().values().stream().anyMatch(v -> v == null || v.length() > 120))
            throw ApiException.invalid("Giá trị bộ lọc không hợp lệ.");
        // Gọi provider ngoài transaction để không giữ kết nối database trong lúc chờ phản hồi.
        Outcome outcome = provider.recommend(input);
        return transaction.execute(status -> save(userId, sessionKey, input, outcome));
    }

    private RecommendationResponse save(UUID userId, String sessionKey, Input input, Outcome outcome) {
        UUID id = UUID.randomUUID();
        recommendations.saveRequest(
                id, userId, sessionKey, input, outcome.personalized(), outcome.modelVersion(), outcome.status());
        List<RecommendationItem> items = new ArrayList<>();
        int position = 0;
        for (var result : outcome.results()) {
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
        return new RecommendationResponse(
                id, outcome.status(), outcome.modelVersion(), outcome.personalized(), outcome.note(), items);
    }

    public List<RecommendationSummary> history(UUID userId, int page, int size) {
        return recommendations.history(userId, size, Paging.offset(page, size)).stream()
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
