package vn.nhom05.smartstore.recommendation.repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.nhom05.smartstore.common.Json;
import vn.nhom05.smartstore.common.Rows;
import vn.nhom05.smartstore.recommendation.dto.RecommendationDetail;
import vn.nhom05.smartstore.recommendation.dto.RecommendationSummary;
import vn.nhom05.smartstore.recommendation.provider.RecommendationProvider.Input;

/** Truy cập app.recommendation_requests và app.recommendation_results. */
@Repository
public class RecommendationRepository {
    public record VariantNames(String productName, String variantName) {}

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
                "INSERT INTO app.recommendation_requests(id,user_id,category_id,session_key,max_budget,needs_text,preferences,personalized,model_version,status) VALUES (?,?,?,?,?,?,?::jsonb,?,?,?)",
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
            UUID requestId, UUID offerId, int position, BigDecimal score, String reason, BigDecimal priceSnapshot) {
        db.update(
                "INSERT INTO app.recommendation_results(request_id,offer_id,position,score,reason,price_snapshot) VALUES (?,?,?,?,?,?)",
                requestId,
                offerId,
                position,
                score,
                reason,
                priceSnapshot);
    }

    public VariantNames variantNames(UUID variantId) {
        return db.queryForObject(
                "SELECT p.name AS product_name,v.name AS variant_name FROM serving.product_variants v JOIN serving.products p ON p.id=v.product_id WHERE v.id=?",
                (r, n) -> new VariantNames(r.getString("product_name"), r.getString("variant_name")),
                variantId);
    }

    public List<RecommendationSummary> history(UUID userId, int limit) {
        return db.query(
                """
                SELECT q.id,q.category_id,c.name AS category_name,q.max_budget,q.needs_text,q.personalized,q.status,
                       q.requested_at,(SELECT count(*) FROM app.recommendation_results r WHERE r.request_id=q.id) AS item_count
                FROM app.recommendation_requests q LEFT JOIN serving.categories c ON c.id=q.category_id
                WHERE q.user_id=? ORDER BY q.requested_at DESC LIMIT ?
                """,
                (r, n) -> new RecommendationSummary(
                        r.getObject("id", UUID.class),
                        r.getString("category_id"),
                        r.getString("category_name"),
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
                        "SELECT id,category_id,max_budget,needs_text,personalized,status,requested_at FROM app.recommendation_requests WHERE id=? AND user_id=?",
                        (r, n) -> new RecommendationDetail.Request(
                                r.getObject("id", UUID.class),
                                r.getString("category_id"),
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
        return db.query(
                """
                SELECT r.request_id,r.offer_id,r.position,r.score,r.reason,r.price_snapshot,
                       o.variant_id,v.product_id,o.supplier_id,
                       p.name AS product_name,v.name AS variant_name,s.name AS supplier_name
                FROM app.recommendation_results r JOIN serving.offers o ON o.id=r.offer_id
                JOIN serving.product_variants v ON v.id=o.variant_id JOIN serving.products p ON p.id=v.product_id
                JOIN serving.suppliers s ON s.id=o.supplier_id
                WHERE r.request_id=? ORDER BY r.position
                """,
                (r, n) -> new RecommendationDetail.Item(
                        r.getObject("request_id", UUID.class),
                        r.getObject("offer_id", UUID.class),
                        r.getInt("position"),
                        r.getBigDecimal("score"),
                        r.getString("reason"),
                        r.getBigDecimal("price_snapshot"),
                        r.getObject("variant_id", UUID.class),
                        r.getString("product_id"),
                        r.getString("supplier_id"),
                        r.getString("product_name"),
                        r.getString("variant_name"),
                        r.getString("supplier_name")),
                requestId);
    }
}
