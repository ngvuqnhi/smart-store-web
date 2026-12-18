package vn.nhom05.smartstore.product.repository;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import vn.nhom05.smartstore.common.CatalogLabels;
import vn.nhom05.smartstore.common.Rows;
import vn.nhom05.smartstore.product.dto.Offer;
import vn.nhom05.smartstore.product.dto.PricePoint;

@Repository
public class CatalogRepository {
    /** Một sản phẩm trong chỉ mục; {@code priced}: có ít nhất một chào bán có giá. */
    public record IndexRow(
            long productKey,
            String name,
            String brand,
            Long categoryKey,
            String imageUrl,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            int retailerCount,
            boolean priced,
            Instant observedAt,
            long[] retailerKeys,
            Long groupKey,
            boolean displayOnly) {
        public IndexRow(
                long productKey,
                String name,
                String brand,
                Long categoryKey,
                String imageUrl,
                BigDecimal minPrice,
                BigDecimal maxPrice,
                int retailerCount,
                boolean priced,
                Instant observedAt,
                long[] retailerKeys,
                Long groupKey) {
            this(
                    productKey,
                    name,
                    brand,
                    categoryKey,
                    imageUrl,
                    minPrice,
                    maxPrice,
                    retailerCount,
                    priced,
                    observedAt,
                    retailerKeys,
                    groupKey,
                    false);
        }
    }

    public record CategoryRow(long key, Long parentKey, String code, String name) {}

    public record RetailerRow(long key, String code, String website, long listings) {}

    public record ProductRow(
            long key, String name, String brand, Long categoryKey, String description, String imageUrl) {}

    public record SpecRow(String attributeKey, String name, String normalizedValue, String rawValue, String unit) {}

    public record SpecValue(long productKey, String name, String value) {}

    /** Tin cũ cùng nhà bán, cùng link với một tin mới hơn: chỉ còn dùng cho lịch sử giá. */
    public record Replaced(long listingKey, long productKey, long newestListingKey, long newestProductKey) {}

    /**
     * Link tin đăng để nhận ra cùng một trang của nhà bán: bỏ khoảng trắng, phần "#…", dấu "/" cuối và viết thường. Giữ
     * phần "?…" vì có nhà bán dùng nó để chỉ biến thể.
     */
    static String linkKey(String column) {
        return "nullif(lower(regexp_replace(split_part(btrim(" + column + "), '#', 1), '/+$', '')), '')";
    }

    /**
     * Mỗi tin đăng kèm tin mới nhất cùng nhà bán và cùng link (pipeline nạp lại một link thì tạo tin mới, tin cũ vẫn
     * còn). Mới nhất theo lần chụp giá gần nhất, rồi lần thấy cuối, rồi mã tin. Tin không có link chỉ so với chính nó.
     */
    private static final String SAME_LINK =
            """
            SELECT l.listing_key, l.product_key, %1$s AS link,
                   first_value(l.listing_key) OVER same_link AS newest_listing,
                   first_value(l.product_key) OVER same_link AS newest_product
            FROM public.product_listings l
            LEFT JOIN (SELECT listing_key, max(observed_at) AS observed_at
                       FROM public.product_listing_snapshots GROUP BY listing_key) o ON o.listing_key = l.listing_key
            WINDOW same_link AS (
                PARTITION BY l.retailer_key, coalesce(%1$s, 'listing:' || l.listing_key)
                ORDER BY o.observed_at DESC NULLS LAST, l.last_seen_at DESC NULLS LAST, l.listing_key DESC)
            """
                    .formatted(linkKey("l.product_url"));

    static final String PRICE = "CASE WHEN s.price > 0 AND coalesce(s.price_status, 'OK') <> 'ZERO' THEN s.price END";

    /** Tin máy trưng bày nhận ra qua URL; nhận diện theo tên nằm ở Offer.isDisplayUnitName. */
    static final String DISPLAY_URL = "(l.product_url ~* '[-/](demo|trung-bay)(-|$)')";

    /**
     * Tình trạng hàng theo dữ liệu gốc. Chỉ trả trong API cho đủ dữ liệu; web không hiển thị và không dùng để chọn giá vì
     * dữ liệu tồn kho của các nhà bán không đồng đều.
     */
    static final String AVAILABILITY =
            """
            CASE WHEN s.is_pre_order THEN 'PRE_ORDER'
                 WHEN s.stock_status = 'REPORTED' AND s.stock_quantity > 0 THEN 'IN_STOCK'
                 WHEN s.stock_status = 'REPORTED' AND s.stock_quantity = 0 THEN 'OUT_OF_STOCK'
                 WHEN s.stock_status IN ('IN_STOCK', 'LOW_STOCK', 'OUT_OF_STOCK') THEN s.stock_status
                 ELSE 'UNKNOWN' END""";

    private static final String LATEST_SNAPSHOT =
            """
            LEFT JOIN LATERAL (
                SELECT * FROM public.product_listing_snapshots x WHERE x.listing_key = l.listing_key
                ORDER BY x.is_current DESC, x.observed_at DESC, x.listing_observation_key DESC LIMIT 1) s ON true
            """;

    private static final String OFFERS =
            """
            SELECT l.listing_key, l.product_key, l.retailer_key, r.retailer_name,
                   %s AS price,
                   CASE WHEN s.original_price > 0 THEN s.original_price END AS original_price,
                   %s AS availability,
                   l.product_url, s.observed_at,
                   r.is_active AS visible, %s AS display_url,
                   p.product_name, p.brand, p.category_key, coalesce(l.image_url, p.image_url) AS image_url
            FROM public.product_listings l
            JOIN public.products p ON p.product_key = l.product_key
            JOIN public.retailers r ON r.retailer_key = l.retailer_key
            %s"""
                    .formatted(PRICE, AVAILABILITY, DISPLAY_URL, LATEST_SNAPSHOT);

    /** Có giá trước, máy mới trước máy trưng bày, rồi rẻ trước (cùng thứ tự với Offer.BEST). */
    private static final String BEST_FIRST = "(o.price IS NOT NULL) DESC, o.display_url, o.price NULLS LAST, o.listing_key";

    private static final RowMapper<Offer> OFFER = (r, n) -> new Offer(
            r.getString("listing_key"),
            r.getString("product_key"),
            r.getString("retailer_key"),
            CatalogLabels.retailerName(r.getString("retailer_name")),
            r.getBigDecimal("price"),
            r.getBigDecimal("original_price"),
            r.getString("availability"),
            r.getString("product_url"),
            Objects.toString(Rows.instant(r, "observed_at"), null),
            r.getBoolean("visible"),
            r.getBoolean("display_url") || Offer.isDisplayUnitName(r.getString("product_name")));

    private final JdbcTemplate db;

    private static final Logger log = LoggerFactory.getLogger(CatalogRepository.class);

    public CatalogRepository(JdbcTemplate db) {
        this.db = db;
    }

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
                       a.min_price, a.max_price, coalesce(a.retailers, 0) AS retailer_count,
                       coalesce(a.priced, false) AS priced, a.observed_at, a.retailer_keys,
                       coalesce(a.display_only, false) AS display_only
                FROM public.products p
                LEFT JOIN (
                    SELECT l.product_key,
                           coalesce(min(%1$s) FILTER (WHERE NOT %4$s), min(%1$s)) AS min_price,
                           max(%1$s) AS max_price,
                           count(DISTINCT l.retailer_key) AS retailers,
                           bool_and(%4$s) AS display_only,
                           bool_or((%1$s) IS NOT NULL) AS priced,
                           min(l.image_url) AS image_url, max(s.observed_at) AS observed_at,
                           array_agg(DISTINCT l.retailer_key) AS retailer_keys
                    FROM public.product_listings l
                    JOIN public.retailers r ON r.retailer_key = l.retailer_key AND r.is_active
                    JOIN (%3$s) k ON k.listing_key = l.listing_key AND k.newest_listing = l.listing_key
                    %2$s
                    GROUP BY l.product_key) a ON a.product_key = p.product_key
                """
                        .formatted(PRICE, LATEST_SNAPSHOT, SAME_LINK, DISPLAY_URL),
                (r, n) -> new IndexRow(
                        r.getLong("product_key"),
                        r.getString("product_name"),
                        r.getString("brand"),
                        r.getObject("category_key", Long.class),
                        r.getString("image_url"),
                        r.getBigDecimal("min_price"),
                        r.getBigDecimal("max_price"),
                        r.getInt("retailer_count"),
                        r.getBoolean("priced"),
                        Rows.instant(r, "observed_at"),
                        retailerKeys(r.getArray("retailer_keys")),
                        r.getObject("product_group_key", Long.class),
                        r.getBoolean("display_only")));
    }

    /** Tin cũ đã có tin mới hơn cùng nhà bán, cùng link. */
    public List<Replaced> replacedListings() {
        return db.query(
                "SELECT listing_key, product_key, newest_listing, newest_product FROM (" + SAME_LINK + ") k"
                        + " WHERE listing_key <> newest_listing",
                (r, n) -> new Replaced(
                        r.getLong("listing_key"),
                        r.getLong("product_key"),
                        r.getLong("newest_listing"),
                        r.getLong("newest_product")));
    }

    /**
     * Sản phẩm không còn tin đăng nào (pipeline đã chuyển tin sang sản phẩm mới) và sản phẩm đang giữ tin mới nhất có
     * cùng link với nó.
     */
    public Map<Long, Long> productsMovedByLink() {
        Map<Long, Long> moved = new HashMap<>();
        db.query(
                """
                SELECT p.product_key, k.newest_product
                FROM public.products p
                JOIN (%s) k ON k.link = %s AND k.listing_key = k.newest_listing
                WHERE NOT EXISTS (SELECT 1 FROM public.product_listings x WHERE x.product_key = p.product_key)
                """
                        .formatted(SAME_LINK, linkKey("p.product_url")),
                (RowCallbackHandler) r -> moved.putIfAbsent(r.getLong("product_key"), r.getLong("newest_product")));
        return moved;
    }

    private static long[] retailerKeys(Array array) throws SQLException {
        if (array == null) return new long[0];
        Object[] values = (Object[]) array.getArray();
        return Arrays.stream(values)
                .mapToLong(v -> ((Number) v).longValue())
                .sorted()
                .toArray();
    }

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

    /** Mã web theo gold_key (khoá Gold mà nhóm AI dùng làm product_id / listing_key). */
    public Map<String, String> keysByGold(String table, Collection<String> goldKeys) {
        String column =
                switch (table) {
                    case "products" -> "product_key";
                    case "product_listings" -> "listing_key";
                    default -> throw new IllegalArgumentException(table);
                };
        if (goldKeys.isEmpty()) return Map.of();
        Map<String, String> keys = new HashMap<>();
        try {
            db.query(
                    "SELECT gold_key, " + column + " AS id FROM public." + table + " WHERE gold_key IN ("
                            + placeholders(goldKeys.size()) + ")",
                    (RowCallbackHandler) r -> keys.putIfAbsent(r.getString("gold_key"), r.getString("id")),
                    goldKeys.toArray());
        } catch (BadSqlGrammarException e) {
            // Catalog chưa có cột gold_key: bỏ qua ánh xạ, gợi ý của AI vẫn hiện nhưng không có nút mua/lưu.
            log.warn(
                    "Catalog chưa có cột gold_key ở {}: {}",
                    table,
                    e.getMostSpecificCause().getMessage());
            return Map.of();
        }
        return keys;
    }

    public Set<Long> knownProducts(Collection<Long> keys) {
        if (keys.isEmpty()) return Set.of();
        return new HashSet<>(db.queryForList(
                "SELECT product_key FROM public.products WHERE product_key IN (" + placeholders(keys.size()) + ")",
                Long.class,
                keys.toArray()));
    }

    public List<Offer> offersOfProducts(Collection<Long> productKeys) {
        if (productKeys.isEmpty()) return List.of();
        return db.query(
                "SELECT * FROM (" + OFFERS + " WHERE l.product_key IN (" + placeholders(productKeys.size())
                        + ")) o ORDER BY o.product_key, " + BEST_FIRST,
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

    /** Lịch sử giá gộp từ các tin đăng cho (tin hiện tại và các tin cũ cùng link). */
    public List<PricePoint> priceHistory(Collection<Long> listingKeys) {
        if (listingKeys.isEmpty()) return List.of();
        return db.query(
                ("SELECT s.observed_at, %s AS price, %s AS availability FROM public.product_listing_snapshots s"
                                + " WHERE s.listing_key IN (" + placeholders(listingKeys.size()) + ")"
                                + " ORDER BY s.observed_at, s.listing_observation_key")
                        .formatted(PRICE, AVAILABILITY),
                (r, n) -> new PricePoint(
                        Rows.instant(r, "observed_at"), r.getBigDecimal("price"), r.getString("availability")),
                listingKeys.toArray());
    }

    public List<String> listingImages(long productKey) {
        return db.queryForList(
                "SELECT image_url FROM public.product_listings WHERE product_key = ?"
                        + " AND image_url IS NOT NULL ORDER BY listing_key",
                String.class,
                productKey);
    }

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

    public List<SpecValue> specValues(Collection<Long> productKeys, Collection<String> specNames) {
        if (productKeys.isEmpty() || specNames.isEmpty()) return List.of();
        List<Object> args = new ArrayList<>(productKeys);
        args.addAll(specNames);
        return db.query(
                "SELECT product_key, spec_name, coalesce(raw_value, normalized_value) AS value"
                        + " FROM public.product_specifications"
                        + " WHERE product_key IN (" + placeholders(productKeys.size()) + ")"
                        + " AND spec_name IN (" + placeholders(specNames.size()) + ")"
                        + " AND coalesce(raw_value, normalized_value) IS NOT NULL"
                        + " ORDER BY product_key, product_spec_key",
                (r, n) -> new SpecValue(r.getLong("product_key"), r.getString("spec_name"), r.getString("value")),
                args.toArray());
    }
}
