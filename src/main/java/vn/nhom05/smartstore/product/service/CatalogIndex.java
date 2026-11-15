package vn.nhom05.smartstore.product.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.nhom05.smartstore.common.CatalogLabels;
import vn.nhom05.smartstore.common.Formats;
import vn.nhom05.smartstore.product.dto.Category;
import vn.nhom05.smartstore.product.dto.Supplier;
import vn.nhom05.smartstore.product.repository.CatalogRepository;
import vn.nhom05.smartstore.product.repository.CatalogRepository.CategoryRow;
import vn.nhom05.smartstore.product.repository.CatalogRepository.IndexRow;

/**
 * Bản tóm tắt catalog trong bộ nhớ (mỗi sản phẩm vài trường, ~vài MB cho 30 nghìn sản phẩm) để tìm kiếm không dấu,
 * lọc, sắp xếp và đếm trong vài mili giây thay vì quét database mỗi lần. Chi tiết sản phẩm vẫn đọc từ database.
 * Pipeline nạp dữ liệu theo đợt, nên bản tóm tắt được làm mới định kỳ (app.catalog-refresh, mặc định 10 phút).
 */
@Component
public class CatalogIndex {
    private static final Logger log = LoggerFactory.getLogger(CatalogIndex.class);

    /** Một sản phẩm đang bán. searchText: tên, thương hiệu, danh mục đã bỏ dấu để so khớp. */
    public record Entry(
            long key,
            String name,
            String brand,
            Long categoryKey,
            String imageUrl,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            int retailerCount,
            boolean inStock,
            Instant observedAt,
            String searchText,
            long[] retailerKeys) {
        public String id() {
            return Long.toString(key);
        }

        /** Có nhà bán này trong các listing đang bán (retailerKeys đã sắp xếp). */
        public boolean soldBy(long retailerKey) {
            return Arrays.binarySearch(retailerKeys, retailerKey) >= 0;
        }
    }

    public record Snapshot(
            List<Entry> entries,
            Map<Long, Entry> byKey,
            Map<Long, Category> categoryByKey,
            Map<Long, List<Long>> childrenByKey,
            List<Supplier> suppliers,
            Instant loadedAt) {}

    private final CatalogRepository catalog;
    private volatile Snapshot snapshot;

    public CatalogIndex(CatalogRepository catalog) {
        this.catalog = catalog;
    }

    public Snapshot get() {
        Snapshot current = snapshot;
        if (current != null) return current;
        synchronized (this) {
            if (snapshot == null) snapshot = load();
            return snapshot;
        }
    }

    /** Làm mới định kỳ; lỗi (mất kết nối...) thì giữ bản cũ và thử lại lần sau. */
    @Scheduled(initialDelayString = "${app.catalog-refresh:PT10M}", fixedDelayString = "${app.catalog-refresh:PT10M}")
    public void refresh() {
        try {
            snapshot = load();
        } catch (RuntimeException e) {
            log.warn("Không làm mới được chỉ mục catalog, tiếp tục dùng bản cũ: {}", e.getMessage());
        }
    }

    private Snapshot load() {
        long started = System.nanoTime();
        List<CategoryRow> categoryRows = catalog.categories();
        Map<Long, CategoryRow> rowByKey =
                categoryRows.stream().collect(Collectors.toMap(CategoryRow::key, Function.identity()));
        List<Entry> entries = catalog.indexRows().stream()
                .map(row -> entry(row, rowByKey.get(row.categoryKey())))
                .toList();

        Map<Long, Long> direct = entries.stream()
                .filter(e -> e.categoryKey() != null)
                .collect(Collectors.groupingBy(Entry::categoryKey, Collectors.counting()));
        Map<Long, List<Long>> children = categoryRows.stream()
                .filter(c -> c.parentKey() != null)
                .collect(Collectors.groupingBy(
                        CategoryRow::parentKey, Collectors.mapping(CategoryRow::key, Collectors.toList())));
        Map<Long, Category> categories = new HashMap<>();
        for (CategoryRow row : categoryRows) {
            long count = direct.getOrDefault(row.key(), 0L)
                    + children.getOrDefault(row.key(), List.of()).stream()
                            .mapToLong(child -> direct.getOrDefault(child, 0L))
                            .sum();
            categories.put(
                    row.key(),
                    new Category(
                            Long.toString(row.key()),
                            row.code(),
                            CatalogLabels.categoryName(row.code(), row.name()),
                            CatalogLabels.categoryIcon(row.code()),
                            row.parentKey() == null ? null : Long.toString(row.parentKey()),
                            count));
        }
        List<Supplier> suppliers = catalog.retailers().stream()
                .map(r -> new Supplier(
                        Long.toString(r.key()),
                        r.code(),
                        CatalogLabels.retailerName(r.code()),
                        r.website(),
                        r.listings()))
                .sorted(Comparator.comparing(Supplier::listingCount).reversed())
                .toList();
        Snapshot loaded = new Snapshot(
                entries,
                entries.stream().collect(Collectors.toMap(Entry::key, Function.identity())),
                categories,
                children,
                suppliers,
                Instant.now());
        log.info(
                "Đã nạp chỉ mục catalog: {} sản phẩm, {} danh mục, {} nhà bán trong {} ms",
                entries.size(),
                categories.size(),
                suppliers.size(),
                (System.nanoTime() - started) / 1_000_000);
        return loaded;
    }

    private static Entry entry(IndexRow row, CategoryRow category) {
        String categoryText = category == null
                ? CatalogLabels.UNCATEGORIZED_NAME
                : CatalogLabels.categoryName(category.code(), category.name()) + " " + category.name();
        String text = String.join(" ", row.name(), row.brand() == null ? "" : row.brand(), categoryText);
        return new Entry(
                row.productKey(),
                row.name(),
                row.brand(),
                row.categoryKey(),
                row.imageUrl(),
                row.minPrice(),
                row.maxPrice(),
                row.retailerCount(),
                row.inStock(),
                row.observedAt(),
                Formats.normalize(text),
                row.retailerKeys());
    }
}
