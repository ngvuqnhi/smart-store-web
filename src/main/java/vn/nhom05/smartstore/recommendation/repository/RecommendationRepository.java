package vn.nhom05.smartstore.recommendation.repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.nhom05.smartstore.common.Json;
import vn.nhom05.smartstore.common.Rows;
import vn.nhom05.smartstore.config.CatalogSchema;
import vn.nhom05.smartstore.recommendation.dto.RecommendationDetail;
import vn.nhom05.smartstore.recommendation.dto.RecommendationSummary;
import vn.nhom05.smartstore.recommendation.provider.RecommendationProvider.Input;

/** Truy cập app.recommendation_requests và app.recommendation_results. */
@Repository
public class RecommendationRepository {
    public record VariantNames(String productName, String variantName) {}

    private final JdbcTemplate db;
    private final Json json;
    private final CatalogSchema schema;

    public RecommendationRepository(JdbcTemplate db, Json json, CatalogSchema schema) {
        this.db = db;
        this.json = json;
        this.schema = schema;
    }

    private String sql(String query) {
        return query.replace("public.", schema.name() + ".");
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

    public VariantNames variantNames(String variantId) {
        return db.queryForObject(
                sql(                "SELECT p.product_name, l.product_url AS variant_name FROM public.product_listings l JOIN public.products p ON p.product_key=l.product_key WHERE l.listing_key::text=?"),
                (r, n) -> new VariantNames(r.getString("product_name"), r.getString("variant_name")),
                variantId);
    }

    public List<RecommendationSummary> history(UUID userId, int limit) {
        return db.query(
                sql("""
                SELECT q.id,q.category_key,c.category_name,q.max_budget,q.needs_text,q.personalized,q.status,
                       q.requested_at,(SELECT count(*) FROM app.recommendation_results r WHERE r.request_id=q.id) AS item_count
                FROM app.recommendation_requests q LEFT JOIN public.categories c ON c.category_key::text=q.category_key
                WHERE q.user_id=? ORDER BY q.requested_at DESC LIMIT ?
                """),
                (r, n) -> new RecommendationSummary(
                        r.getObject("id", UUID.class),
                        r.getString("category_key"),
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
        return db.query(
                sql("""
                SELECT r.request_id,r.listing_key,r.position,r.score,r.reason,r.price_snapshot,
                       l.listing_key,l.listing_key,p.product_key,l.retailer_key,
                       p.product_name,l.product_url,rtr.retailer_name AS supplier_name
                FROM app.recommendation_results r JOIN public.product_listings l ON l.listing_key::text=r.listing_key
                JOIN public.products p ON p.product_key=l.product_key
                JOIN public.retailers rtr ON rtr.retailer_key=l.retailer_key
                WHERE r.request_id=? ORDER BY r.position
                """),
                (r, n) -> new RecommendationDetail.Item(
                        r.getObject("request_id", UUID.class),
                        r.getString("listing_key"),
                        r.getInt("position"),
                        r.getBigDecimal("score"),
                        r.getString("reason"),
                        r.getBigDecimal("price_snapshot"),
                        r.getString("listing_key"),
                        r.getString("product_key"),
                        r.getString("retailer_key"),
                        r.getString("product_name"),
                        r.getString("variant_name"),
                        r.getString("supplier_name")),
                requestId);
    }
}
