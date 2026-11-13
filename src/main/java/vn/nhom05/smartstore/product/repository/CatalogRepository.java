package vn.nhom05.smartstore.product.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import vn.nhom05.smartstore.common.Json;
import vn.nhom05.smartstore.common.Rows;
import vn.nhom05.smartstore.config.CatalogSchema;
import vn.nhom05.smartstore.product.dto.Category;
import vn.nhom05.smartstore.product.dto.Offer;
import vn.nhom05.smartstore.product.dto.PricePoint;
import vn.nhom05.smartstore.product.dto.Supplier;
import vn.nhom05.smartstore.product.dto.Variant;

/** Reads the public Supabase catalog. Each product listing is exposed as one variant/offer. */
@Repository
public class CatalogRepository {
    public record ProductRow(
            String id, String name, String brand, String categoryId, String categoryName, String description, String imageUrl) {}

    private static final String OFFER_SQL = """
            SELECT l.listing_key::text AS id, l.listing_key::text AS variant_id, l.product_key::text AS product_key,
                   l.retailer_key::text AS supplier_id, r.retailer_name AS supplier_name,
                   s.price, s.original_price, s.stock_status AS availability,
                   l.product_url AS source_url, s.observed_at AS crawled_at,
                   (l.is_active AND p.is_active AND r.is_active
                    AND c.category_status IN ('ACTIVE','active','1','true')
                    AND COALESCE(s.is_current, false)) AS visible
            FROM public.product_listings l
            JOIN public.products p ON p.product_key=l.product_key
            JOIN public.categories c ON c.category_key=p.category_key
            JOIN public.retailers r ON r.retailer_key=l.retailer_key
            LEFT JOIN public.product_listing_snapshots s
              ON s.listing_key=l.listing_key AND s.is_current
            """;

    private static final RowMapper<Offer> OFFER = (r, n) -> new Offer(
            r.getString("id"), r.getString("variant_id"), r.getString("product_key"),
            r.getString("supplier_id"), r.getString("supplier_name"), r.getBigDecimal("price"),
            r.getBigDecimal("original_price"), r.getString("availability"),
            r.getString("source_url"), String.valueOf(Rows.instant(r, "crawled_at")), r.getBoolean("visible"));

    private final JdbcTemplate db;
    private final Json json;
    private final CatalogSchema schema;

    public CatalogRepository(JdbcTemplate db, Json json, CatalogSchema schema) {
        this.db = db;
        this.json = json;
        this.schema = schema;
    }

    private String sql(String query) {
        return query.replace("public.", schema.name() + ".");
    }

    public List<Category> categories() {
        return db.query(sql(
                "SELECT category_key::text,category_name,category_code FROM public.categories WHERE category_status IN ('ACTIVE','active','1','true') ORDER BY category_key"),
                (r, n) -> new Category(r.getString("category_key"), r.getString("category_name"), r.getString("category_code"), null));
    }

    public List<Supplier> suppliers() {
        return db.query(sql(
                "SELECT retailer_key::text,retailer_name FROM public.retailers WHERE is_active ORDER BY retailer_key"),
                (r, n) -> new Supplier(r.getString("retailer_key"), r.getString("retailer_name"), null, null, null));
    }

    /** A listing is the variant; specifications are attached to its product. */
    public List<Variant> variants(String productId) {
        return db.query(sql("""
                SELECT l.listing_key::text, l.product_url, COALESCE(jsonb_object_agg(ps.spec_name, ps.normalized_value)
                       FILTER (WHERE ps.spec_name IS NOT NULL), '{}'::jsonb) AS specs
                FROM public.product_listings l
                LEFT JOIN public.product_specifications ps ON ps.product_key=l.product_key
                WHERE l.product_key::text=? GROUP BY l.listing_key,l.product_url ORDER BY l.listing_key
                """),
                (r, n) -> new Variant(r.getString("listing_key"), r.getString("product_url"),
                        r.getString("listing_key"), json.object(r.getString("specs"))), productId);
    }

    public Optional<Offer> offer(String id) {
        return db.query(sql(OFFER_SQL + " WHERE l.listing_key::text=?"), OFFER, id).stream().findFirst();
    }

    public List<Offer> offersByVariant(String variantId) {
        return db.query(sql(OFFER_SQL + " WHERE l.listing_key::text=? ORDER BY s.price NULLS LAST,l.listing_key"), OFFER, variantId);
    }

    public List<PricePoint> priceHistory(String offerId) {
        return db.query(sql(
                "SELECT observed_at,price,stock_status AS availability FROM public.product_listing_snapshots WHERE listing_key::text=? ORDER BY observed_at"),
                (r, n) -> new PricePoint(Rows.instant(r, "observed_at"), r.getBigDecimal("price"), r.getString("availability")),
                offerId);
    }

    public Optional<ProductRow> product(String id) {
        return db.query(sql("""
                SELECT p.product_key::text,p.product_name,p.brand,p.category_key::text,c.category_name,p.description,p.image_url
                FROM public.products p JOIN public.categories c ON c.category_key=p.category_key
                WHERE p.product_key::text=? AND p.is_active
                  AND c.category_status IN ('ACTIVE','active','1','true')
                """),
                (r, n) -> new ProductRow(r.getString("product_key"), r.getString("product_name"),
                        r.getString("brand"), r.getString("category_key"), r.getString("category_name"),
                        r.getString("description"), r.getString("image_url")), id)
                .stream().findFirst();
    }

    public List<String> activeProductIds() {
        return db.queryForList(sql(
                "SELECT p.product_key::text FROM public.products p JOIN public.categories c ON c.category_key=p.category_key WHERE p.is_active AND c.category_status IN ('ACTIVE','active','1','true') ORDER BY p.product_key"), String.class);
    }

    public List<String> activeProductIds(int limit) {
        return db.queryForList(sql(
                "SELECT p.product_key::text FROM public.products p JOIN public.categories c ON c.category_key=p.category_key WHERE p.is_active AND c.category_status IN ('ACTIVE','active','1','true') ORDER BY p.product_key LIMIT ?"),
                String.class,
                limit);
    }

    public List<String> activeProductIdsByCategory(String productId, String categoryId, int limit) {
        return db.queryForList(sql(
                "SELECT p.product_key::text FROM public.products p JOIN public.categories c ON c.category_key=p.category_key WHERE p.product_key::text<>? AND p.category_key::text=? AND p.is_active AND c.category_status IN ('ACTIVE','active','1','true') ORDER BY p.product_key LIMIT ?"),
                String.class,
                productId,
                categoryId,
                limit);
    }
}
