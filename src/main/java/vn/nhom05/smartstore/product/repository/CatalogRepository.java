package vn.nhom05.smartstore.product.repository;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import vn.nhom05.smartstore.common.CatalogLabels;
import vn.nhom05.smartstore.common.Rows;
import vn.nhom05.smartstore.product.dto.Offer;
import vn.nhom05.smartstore.product.dto.PricePoint;

/**
 * Đọc catalog trong schema public (database dùng chung ở production, bản sao cùng cấu trúc ở dev/test: db/dev/V5).
 * Khóa của pipeline là bigint: luôn so sánh trực tiếp trên cột (không ép kiểu cột) để PostgreSQL dùng được index.
 * Web không bao giờ ghi vào catalog.
 */
@Repository
public class CatalogRepository {
    /** Một dòng của chỉ mục tìm kiếm: mỗi sản phẩm đang bán một dòng, giá/tình trạng đã tổng hợp từ các listing. */
    public record IndexRow(
            long productKey,
            String name,
            String brand,
            Long categoryKey,
            String imageUrl,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            BigDecimal buyablePrice,
            int retailerCount,
            boolean inStock,
            Instant observedAt,
            long[] retailerKeys,
            Long groupKey) {}

    public record CategoryRow(long key, Long parentKey, String code, String name) {}

    public record RetailerRow(long key, String code, String website, long listings) {}

    public record ProductRow(
            long key, String name, String brand, Long categoryKey, String description, String imageUrl) {}

    public record SpecRow(String attributeKey, String name, String normalizedValue, String rawValue, String unit) {}

    /** Một giá trị thông số dùng để lọc đề xuất (RAM, ổ cứng). */
    public record SpecValue(long productKey, String name, String value) {}

    // Quy đổi dữ liệu pipeline sang cách web hiểu (sửa duy nhất ở đây):
    // - giá 0 hoặc price_status ZERO là "chưa có giá";
    // - tình trạng bán lấy từ trường nghiệp vụ của snapshot (nhóm dữ liệu xác nhận 22/11): is_pre_order là đặt trước;
    //   stock_status REPORTED: số lượng > 0 là còn hàng, = 0 là hết hàng; UNKNOWN/thiếu là chưa rõ.
    // - KHÔNG dùng is_active/is_current làm trạng thái bán: đó là cờ chất lượng của bản Gold (quan sát valid, VERIFIED,
    //   không xung đột, phân loại được). Một nguồn crawl lỗi làm cả nguồn thành false (FPT Shop, Phong Vũ ngày 21/11)
    //   trong khi sản phẩm vẫn bán trên sàn, và cờ đổi theo từng lần chạy Gold.
    static final String PRICE = "CASE WHEN s.price > 0 AND coalesce(s.price_status, 'OK') <> 'ZERO' THEN s.price END";

    static final String AVAILABILITY =
            """
            CASE WHEN s.is_pre_order THEN 'PRE_ORDER'
                 WHEN s.stock_status = 'REPORTED' AND s.stock_quantity > 0 THEN 'IN_STOCK'
                 WHEN s.stock_status = 'REPORTED' AND s.stock_quantity = 0 THEN 'OUT_OF_STOCK'
                 WHEN s.stock_status IN ('IN_STOCK', 'LOW_STOCK', 'OUT_OF_STOCK') THEN s.stock_status
                 ELSE 'UNKNOWN' END""";

    /**
     * Lần ghi nhận dùng cho giá/tình trạng hiện tại của listing l: quan sát hiện hành của bản Gold nếu có (đã kiểm định),
     * không thì quan sát mới nhất. Nhờ vậy listing không có quan sát hiện hành (nguồn crawl lỗi) vẫn hiển thị, kèm thời
     * điểm ghi nhận để người dùng biết giá cũ đến đâu.
     */
    private static final String LATEST_SNAPSHOT =
            """
            LEFT JOIN LATERAL (
                SELECT * FROM public.product_listing_snapshots x WHERE x.listing_key = l.listing_key
                ORDER BY x.is_current DESC, x.observed_at DESC, x.listing_observation_key DESC LIMIT 1) s ON true
            """;

    /** Chào bán kèm tên sản phẩm; dùng như bảng con: SELECT ... FROM (OFFERS WHERE ...) o. */
    private static final String OFFERS =
            """
            SELECT l.listing_key, l.product_key, l.retailer_key, r.retailer_name,
                   %s AS price,
                   CASE WHEN s.original_price > 0 THEN s.original_price END AS original_price,
                   %s AS availability,
                   l.product_url, s.observed_at,
                   r.is_active AS visible,
                   p.product_name, p.brand, p.category_key, coalesce(l.image_url, p.image_url) AS image_url
            FROM public.product_listings l
            JOIN public.products p ON p.product_key = l.product_key
            JOIN public.retailers r ON r.retailer_key = l.retailer_key
            %s"""
                    .formatted(PRICE, AVAILABILITY, LATEST_SNAPSHOT);

    /** Tình trạng mua được dạng SQL: ('IN_STOCK', 'LOW_STOCK'), cùng danh sách với {@link Offer#BUYABLE}. */
    static final String BUYABLE =
            Offer.BUYABLE.stream().sorted().map(s -> "'" + s + "'").collect(Collectors.joining(", ", "(", ")"));

    /** Thứ tự ưu tiên chào bán: còn mua được trước, rẻ trước. */
    private static final String BEST_FIRST =
            "(o.availability IN " + BUYABLE + " AND o.price IS NOT NULL) DESC, o.price NULLS LAST, o.listing_key";

    private static final RowMapper<Offer> OFFER = (r, n) -> new Offer(
            r.getString("listing_key"),
            r.getString("product_key"),
            r.getString("retailer_key"),
            CatalogLabels.retailerName(r.getString("retailer_name")),
            r.getBigDecimal("price"),
            r.getBigDecimal("original_price"),
            r.getString("availability"),
            r.getString("product_url"),
            Objects.toString(Rows.instant(r, "observed_at"), null), // listing chưa có snapshot: null, không phải "null"
            r.getBoolean("visible"));

    private final JdbcTemplate db;

    public CatalogRepository(JdbcTemplate db) {
        this.db = db;
    }

    /** Mã từ URL/JSON sang khóa bigint; chuỗi không phải số nguyên dương thì không khớp sản phẩm nào. */
    public static Long key(String id) {
        return id != null && id.matches("\\d{1,18}") ? Long.valueOf(id) : null;
    }

    private static String placeholders(int count) {
        return String.join(",", Collections.nCopies(count, "?"));
    }

    public List<IndexRow> indexRows() {
        return db.query(
                """
                SELECT p.product_key, p.product_name, p.brand, p.category_key, p.product_group_key,
                       coalesce(p.image_url, a.image_url) AS image_url,
                       a.min_price, a.max_price, a.buyable_price, coalesce(a.retailers, 0) AS retailer_count,
                       coalesce(a.in_stock, false) AS in_stock, a.observed_at, a.retailer_keys
                FROM public.products p
                LEFT JOIN (
                    SELECT l.product_key,
                           min(%1$s) AS min_price, max(%1$s) AS max_price,
                           count(DISTINCT l.retailer_key) AS retailers,
                           min(%1$s) FILTER (WHERE (%2$s) IN %4$s) AS buyable_price,
                           bool_or((%2$s) IN %4$s AND (%1$s) IS NOT NULL) AS in_stock,
                           min(l.image_url) AS image_url, max(s.observed_at) AS observed_at,
                           array_agg(DISTINCT l.retailer_key) AS retailer_keys
                    FROM public.product_listings l
                    JOIN public.retailers r ON r.retailer_key = l.retailer_key AND r.is_active
                    %3$s
                    GROUP BY l.product_key) a ON a.product_key = p.product_key
                """
                        .formatted(PRICE, AVAILABILITY, LATEST_SNAPSHOT, BUYABLE),
                (r, n) -> new IndexRow(
                        r.getLong("product_key"),
                        r.getString("product_name"),
                        r.getString("brand"),
                        r.getObject("category_key", Long.class),
                        r.getString("image_url"),
                        r.getBigDecimal("min_price"),
                        r.getBigDecimal("max_price"),
                        r.getBigDecimal("buyable_price"),
                        r.getInt("retailer_count"),
                        r.getBoolean("in_stock"),
                        Rows.instant(r, "observed_at"),
                        retailerKeys(r.getArray("retailer_keys")),
                        r.getObject("product_group_key", Long.class)));
    }

    private static long[] retailerKeys(Array array) throws SQLException {
        if (array == null) return new long[0];
        Object[] values = (Object[]) array.getArray();
        return Arrays.stream(values)
                .mapToLong(v -> ((Number) v).longValue())
                .sorted()
                .toArray();
    }

    /**
     * Mọi danh mục trừ danh mục đã ngừng dùng. Không lọc theo giá trị "đang dùng" vì pipeline đổi cách ghi trạng thái
     * (từng là active, nay là CONFIGURED_UNVERIFIED/UNKNOWN); lọc như vậy làm mọi sản phẩm thành "Chưa phân loại".
     */
    public List<CategoryRow> categories() {
        return db.query(
                "SELECT category_key, parent_category_key, category_code, category_name FROM public.categories"
                        + " WHERE lower(coalesce(category_status, ''))"
                        + " NOT IN ('inactive', 'disabled', 'deleted', 'archived', '0', 'false')"
                        + " ORDER BY category_key",
                (r, n) -> new CategoryRow(
                        r.getLong("category_key"),
                        r.getObject("parent_category_key", Long.class),
                        r.getString("category_code"),
                        r.getString("category_name")));
    }

    public List<RetailerRow> retailers() {
        return db.query(
                """
                SELECT r.retailer_key, r.retailer_name,
                       substring(min(l.product_url) FROM '^(https?://[^/]+)') AS website,
                       count(l.listing_key) AS listings
                FROM public.retailers r
                LEFT JOIN public.product_listings l ON l.retailer_key = r.retailer_key
                WHERE r.is_active
                GROUP BY r.retailer_key, r.retailer_name ORDER BY r.retailer_key
                """,
                (r, n) -> new RetailerRow(
                        r.getLong("retailer_key"),
                        r.getString("retailer_name"),
                        r.getString("website"),
                        r.getLong("listings")));
    }

    public Optional<ProductRow> product(long key) {
        return db
                .query(
                        "SELECT product_key, product_name, brand, category_key, description, image_url"
                                + " FROM public.products WHERE product_key = ?",
                        (r, n) -> new ProductRow(
                                r.getLong("product_key"),
                                r.getString("product_name"),
                                r.getString("brand"),
                                r.getObject("category_key", Long.class),
                                r.getString("description"),
                                r.getString("image_url")),
                        key)
                .stream()
                .findFirst();
    }

    /** Khóa nào trong danh sách là sản phẩm có trong catalog. */
    public Set<Long> knownProducts(Collection<Long> keys) {
        if (keys.isEmpty()) return Set.of();
        return new HashSet<>(db.queryForList(
                "SELECT product_key FROM public.products WHERE product_key IN (" + placeholders(keys.size()) + ")",
                Long.class,
                keys.toArray()));
    }

    /** Mọi chào bán (kể cả đang ẩn) của các sản phẩm: trang chi tiết và bảng so sánh, gồm các sản phẩm cùng model. */
    public List<Offer> offersOfProducts(Collection<Long> productKeys) {
        if (productKeys.isEmpty()) return List.of();
        return db.query(
                "SELECT * FROM (" + OFFERS + " WHERE l.product_key IN (" + placeholders(productKeys.size())
                        + ")) o ORDER BY o.product_key, " + BEST_FIRST,
                OFFER,
                productKeys.toArray());
    }

    /** Chào bán tốt nhất đang hiển thị của mỗi sản phẩm (thẻ sản phẩm). */
    public List<Offer> bestOffers(Collection<Long> productKeys) {
        if (productKeys.isEmpty()) return List.of();
        return db.query(
                "SELECT DISTINCT ON (o.product_key) * FROM (" + OFFERS + " WHERE l.product_key IN ("
                        + placeholders(productKeys.size()) + ")) o WHERE o.visible ORDER BY o.product_key, "
                        + BEST_FIRST,
                OFFER,
                productKeys.toArray());
    }

    public Optional<Offer> offer(long listingKey) {
        return db.query("SELECT * FROM (" + OFFERS + " WHERE l.listing_key = ?) o", OFFER, listingKey).stream()
                .findFirst();
    }

    public List<Offer> offers(Collection<Long> listingKeys) {
        if (listingKeys.isEmpty()) return List.of();
        return db.query(
                "SELECT * FROM (" + OFFERS + " WHERE l.listing_key IN (" + placeholders(listingKeys.size()) + ")) o",
                OFFER,
                listingKeys.toArray());
    }

    public List<PricePoint> priceHistory(long listingKey) {
        return db.query(
                ("SELECT s.observed_at, %s AS price, %s AS availability FROM public.product_listing_snapshots s"
                                + " WHERE s.listing_key = ? ORDER BY s.observed_at")
                        .formatted(PRICE, AVAILABILITY),
                (r, n) -> new PricePoint(
                        Rows.instant(r, "observed_at"), r.getBigDecimal("price"), r.getString("availability")),
                listingKey);
    }

    /** Ảnh của các listing (một ô có thể chứa nhiều URL; service tách sau). */
    public List<String> listingImages(long productKey) {
        return db.queryForList(
                "SELECT image_url FROM public.product_listings WHERE product_key = ?"
                        + " AND image_url IS NOT NULL ORDER BY listing_key",
                String.class,
                productKey);
    }

    /**
     * Mọi thông số của sản phẩm, đã chuẩn hóa (có attribute_key) trước. ProductContent chọn dòng hiển thị: bỏ trường kỹ
     * thuật của trang gốc (url_path, small_image...), dịch mã của CellphoneS (laptop_ram...) sang tiếng Việt.
     */
    public List<SpecRow> specs(long productKey) {
        return db.query(
                """
                SELECT attribute_key, spec_name, normalized_value, raw_value, spec_unit
                FROM public.product_specifications
                WHERE product_key = ?
                ORDER BY (attribute_key IS NULL), product_spec_key
                """,
                (r, n) -> new SpecRow(
                        r.getString("attribute_key"),
                        r.getString("spec_name"),
                        r.getString("normalized_value"),
                        r.getString("raw_value"),
                        r.getString("spec_unit")),
                productKey);
    }

    /** Chào bán của một nhà bán cho các sản phẩm đã chọn (trang nhà bán); chào bán tốt nhất trước. */
    public List<Offer> retailerOffers(long retailerKey, Collection<Long> productKeys) {
        if (productKeys.isEmpty()) return List.of();
        List<Object> args = new ArrayList<>(productKeys);
        args.add(retailerKey);
        return db.query(
                "SELECT * FROM (" + OFFERS + " WHERE l.product_key IN (" + placeholders(productKeys.size())
                        + ") AND l.retailer_key = ?) o WHERE o.visible ORDER BY o.product_key, " + BEST_FIRST,
                OFFER,
                args.toArray());
    }

    /** Thông số dùng để lọc đề xuất của mọi sản phẩm (vài nghìn dòng), nạp cùng chỉ mục catalog. */
    public List<SpecValue> filterSpecs(Collection<String> specNames) {
        if (specNames.isEmpty()) return List.of();
        return db.query(
                "SELECT sp.product_key, sp.spec_name, coalesce(sp.normalized_value, sp.raw_value) AS value"
                        + " FROM public.product_specifications sp"
                        + " JOIN public.products p ON p.product_key = sp.product_key"
                        + " WHERE sp.spec_name IN (" + placeholders(specNames.size()) + ")"
                        + " AND coalesce(sp.normalized_value, sp.raw_value) IS NOT NULL",
                (r, n) -> new SpecValue(r.getLong("product_key"), r.getString("spec_name"), r.getString("value")),
                specNames.toArray());
    }

    /** Chào bán mua được (đang hiển thị, còn hàng, có giá) của các sản phẩm, trong ngân sách nếu có; rẻ nhất trước. */
    public List<Offer> buyableOffers(Collection<Long> productKeys, BigDecimal maxBudget) {
        if (productKeys.isEmpty()) return List.of();
        List<Object> args = new ArrayList<>(productKeys);
        String budget = "";
        if (maxBudget != null) {
            budget = " AND o.price <= ?";
            args.add(maxBudget);
        }
        return db.query(
                "SELECT * FROM (" + OFFERS + " WHERE l.product_key IN (" + placeholders(productKeys.size()) + ")) o"
                        + " WHERE o.visible AND o.availability IN " + BUYABLE + " AND o.price IS NOT NULL" + budget
                        + " ORDER BY o.price, o.listing_key",
                OFFER,
                args.toArray());
    }
}
