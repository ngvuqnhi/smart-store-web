package vn.nhom05.smartstore.product.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import vn.nhom05.smartstore.common.Json;
import vn.nhom05.smartstore.common.Rows;
import vn.nhom05.smartstore.product.dto.Category;
import vn.nhom05.smartstore.product.dto.Offer;
import vn.nhom05.smartstore.product.dto.PricePoint;
import vn.nhom05.smartstore.product.dto.Supplier;
import vn.nhom05.smartstore.product.dto.Variant;

/** Đọc catalog từ schema serving (do pipeline Gold ghi). Web không bao giờ ghi vào serving. */
@Repository
public class CatalogRepository {
    /** Thông tin chung của sản phẩm; service ghép thêm cấu hình và chào bán. */
    public record ProductRow(
            String id,
            String name,
            String brand,
            String categoryId,
            String categoryName,
            String description,
            String imageUrl) {}

    // visible: chào bán chỉ hiển thị khi offer, cấu hình, sản phẩm, danh mục và nhà cung cấp đều đang hoạt động.
    private static final String OFFER_SQL =
            """
            SELECT o.*,v.product_id,s.name AS supplier_name,
                   (o.active AND v.active AND p.active AND c.active AND s.active) AS visible
            FROM serving.offers o JOIN serving.product_variants v ON v.id=o.variant_id
            JOIN serving.products p ON p.id=v.product_id JOIN serving.categories c ON c.id=p.category_id
            JOIN serving.suppliers s ON s.id=o.supplier_id
            """;

    private static final RowMapper<Offer> OFFER = (r, n) -> new Offer(
            r.getObject("id", UUID.class),
            r.getObject("variant_id", UUID.class),
            r.getString("product_id"),
            r.getString("supplier_id"),
            r.getString("supplier_name"),
            r.getBigDecimal("price"),
            r.getBigDecimal("original_price"),
            r.getString("availability"),
            r.getString("source_url"),
            Rows.instant(r, "crawled_at").toString(),
            r.getBoolean("visible"));

    private final JdbcTemplate db;
    private final Json json;

    public CatalogRepository(JdbcTemplate db, Json json) {
        this.db = db;
        this.json = json;
    }

    public List<Category> categories() {
        return db.query(
                "SELECT id,name,description,icon_url FROM serving.categories WHERE active ORDER BY sort_order,id",
                (r, n) -> new Category(
                        r.getString("id"), r.getString("name"), r.getString("description"), r.getString("icon_url")));
    }

    public List<Supplier> suppliers() {
        return db.query(
                "SELECT id,name,website,logo_url,location FROM serving.suppliers WHERE active ORDER BY id",
                (r, n) -> new Supplier(
                        r.getString("id"),
                        r.getString("name"),
                        r.getString("website"),
                        r.getString("logo_url"),
                        r.getString("location")));
    }

    public List<Variant> variants(String productId) {
        return db.query(
                "SELECT id,name,variant_key,specs FROM serving.product_variants WHERE product_id=? AND active ORDER BY variant_key,id",
                (r, n) -> new Variant(
                        r.getObject("id", UUID.class),
                        r.getString("name"),
                        r.getString("variant_key"),
                        json.object(r.getString("specs"))),
                productId);
    }

    /** Kể cả chào bán đang ẩn (active=false), để giỏ hàng vẫn hiện được món đã thêm trước đó. */
    public Optional<Offer> offer(UUID id) {
        return db.query(OFFER_SQL + " WHERE o.id=?", OFFER, id).stream().findFirst();
    }

    public List<Offer> offersByVariant(UUID variantId) {
        return db.query(OFFER_SQL + " WHERE o.variant_id=? ORDER BY o.price NULLS LAST,o.id", OFFER, variantId);
    }

    public List<PricePoint> priceHistory(UUID offerId) {
        return db.query(
                "SELECT recorded_at,price,availability FROM serving.price_history WHERE offer_id=? ORDER BY recorded_at",
                (r, n) -> new PricePoint(
                        Rows.instant(r, "recorded_at"), r.getBigDecimal("price"), r.getString("availability")),
                offerId);
    }

    public Optional<ProductRow> product(String id) {
        return db
                .query(
                        """
                        SELECT p.id,p.name,p.brand,p.category_id,c.name AS category_name,p.description,p.image_url
                        FROM serving.products p JOIN serving.categories c ON c.id=p.category_id
                        WHERE p.id=? AND p.active AND c.active
                        """,
                        (r, n) -> new ProductRow(
                                r.getString("id"),
                                r.getString("name"),
                                r.getString("brand"),
                                r.getString("category_id"),
                                r.getString("category_name"),
                                r.getString("description"),
                                r.getString("image_url")),
                        id)
                .stream()
                .findFirst();
    }

    public List<String> activeProductIds() {
        return db.queryForList(
                "SELECT p.id FROM serving.products p JOIN serving.categories c ON c.id=p.category_id WHERE p.active AND c.active ORDER BY p.id",
                String.class);
    }
}
