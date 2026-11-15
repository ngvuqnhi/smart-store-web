package vn.nhom05.smartstore.recommendation.repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.nhom05.smartstore.common.CatalogLabels;
import vn.nhom05.smartstore.common.Json;
import vn.nhom05.smartstore.common.Rows;
import vn.nhom05.smartstore.recommendation.dto.RecommendationDetail;
import vn.nhom05.smartstore.recommendation.dto.RecommendationSummary;
import vn.nhom05.smartstore.recommendation.provider.RecommendationProvider.Input;

/** Truy cập app.recommendation_requests và app.recommendation_results. */
@Repository
public class RecommendationRepository {
    private final JdbcTemplate db;
    private final Json json;

    public RecommendationRepository(JdbcTemplate db, Json json) {
        this.db = db;
        this.json = json;
    }

    public void saveRequest(
            UUID id,
            UUID userId,
            String sessionKey,
            Input input,
            boolean personalized,
            String modelVersion,
            String status) {
        db.update(
                "INSERT INTO app.recommendation_requests(id,user_id,category_key,session_key,max_budget,needs_text,preferences,personalized,model_version,status) VALUES (?,?,?,?,?,?,?::jsonb,?,?,?)",
                id,
                userId,
                input.categoryId(),
                sessionKey,
                input.maxBudget(),
                input.needsText(),
                json.write(input.preferences()),
                personalized,
                modelVersion,
                status);
    }

    public void saveResult(
            UUID requestId, String offerId, int position, BigDecimal score, String reason, BigDecimal priceSnapshot) {
        db.update(
                "INSERT INTO app.recommendation_results(request_id,listing_key,position,score,reason,price_snapshot) VALUES (?,?,?,?,?,?)",
                requestId,
                offerId,
                position,
                score,
                reason,
                priceSnapshot);
    }

    /** categoryName để trống: service điền tên tiếng Việt từ chỉ mục catalog. */
    public List<RecommendationSummary> history(UUID userId, int limit) {
        return db.query(
                """
                SELECT q.id,q.category_key,q.max_budget,q.needs_text,q.personalized,q.status,q.requested_at,
                       (SELECT count(*) FROM app.recommendation_results r WHERE r.request_id=q.id) AS item_count
                FROM app.recommendation_requests q
                WHERE q.user_id=? ORDER BY q.requested_at DESC LIMIT ?
                """,
                (r, n) -> new RecommendationSummary(
                        r.getObject("id", UUID.class),
                        r.getString("category_key"),
                        null,
                        r.getBigDecimal("max_budget"),
                        r.getString("needs_text"),
                        r.getBoolean("personalized"),
                        r.getString("status"),
                        Rows.instant(r, "requested_at"),
                        r.getLong("item_count")),
                userId,
                limit);
    }

    /** Chỉ trả yêu cầu của đúng tài khoản; của người khác coi như không tồn tại. */
    public Optional<RecommendationDetail.Request> findRequest(UUID id, UUID userId) {
        return db
                .query(
                        "SELECT id,category_key,max_budget,needs_text,personalized,status,requested_at FROM app.recommendation_requests WHERE id=? AND user_id=?",
                        (r, n) -> new RecommendationDetail.Request(
                                r.getObject("id", UUID.class),
                                r.getString("category_key"),
                                r.getBigDecimal("max_budget"),
                                r.getString("needs_text"),
                                r.getBoolean("personalized"),
                                r.getString("status"),
                                Rows.instant(r, "requested_at")),
                        id,
                        userId)
                .stream()
                .findFirst();
    }

    public List<RecommendationDetail.Item> items(UUID requestId) {
        // app lưu mã dạng chữ, catalog dùng bigint: đổi kiểu phía app để vẫn dùng được index của catalog.
        return db.query(
                """
                SELECT r.request_id, r.listing_key, r.position, r.score, r.reason, r.price_snapshot,
                       l.product_key, l.retailer_key, p.product_name, rt.retailer_name
                FROM app.recommendation_results r
                LEFT JOIN public.product_listings l
                       ON l.listing_key = CASE WHEN r.listing_key ~ '^[0-9]{1,18}$' THEN r.listing_key::bigint END
                LEFT JOIN public.products p ON p.product_key = l.product_key
                LEFT JOIN public.retailers rt ON rt.retailer_key = l.retailer_key
                WHERE r.request_id = ? ORDER BY r.position
                """,
                (r, n) -> new RecommendationDetail.Item(
                        r.getObject("request_id", UUID.class),
                        r.getString("listing_key"),
                        r.getInt("position"),
                        r.getBigDecimal("score"),
                        r.getString("reason"),
                        r.getBigDecimal("price_snapshot"),
                        r.getString("product_key"),
                        r.getString("retailer_key"),
                        r.getString("product_name"),
                        r.getString("retailer_name") == null
                                ? null
                                : CatalogLabels.retailerName(r.getString("retailer_name"))),
                requestId);
    }
}
