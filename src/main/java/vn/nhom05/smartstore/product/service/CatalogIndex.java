package vn.nhom05.smartstore.product.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.nhom05.smartstore.common.CatalogLabels;
import vn.nhom05.smartstore.common.Formats;
import vn.nhom05.smartstore.product.dto.Category;
import vn.nhom05.smartstore.product.dto.Offer;
import vn.nhom05.smartstore.product.dto.Supplier;
import vn.nhom05.smartstore.product.repository.CatalogRepository;
import vn.nhom05.smartstore.product.repository.CatalogRepository.CategoryRow;
import vn.nhom05.smartstore.product.repository.CatalogRepository.IndexRow;
import vn.nhom05.smartstore.product.repository.CatalogRepository.SpecValue;

/** Chỉ mục catalog trong bộ nhớ: mỗi sản phẩm một {@link Entry}, gom theo model, nạp khi khởi động và định kỳ. */
@Component
public class CatalogIndex {
    private static final Logger log = LoggerFactory.getLogger(CatalogIndex.class);

    public record Entry(
            long key,
            String name,
            String brand,
            Long categoryKey,
            String imageUrl,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            int retailerCount,
            boolean priced,
            Instant observedAt,
            String searchText,
            long[] retailerKeys,
            String compactName,
            Map<String, String> filterSpecs,
            Long groupKey,
            ProductConfig config,
            boolean displayUnit,
            Map<String, String> traits) {
        public String id() {
            return Long.toString(key);
        }

        /** Giá hiện trên thẻ: giá thấp nhất, máy mới trước máy trưng bày. */
        public BigDecimal shownPrice() {
            return minPrice;
        }

        public boolean soldBy(long retailerKey) {
            return Arrays.binarySearch(retailerKeys, retailerKey) >= 0;
        }

        /** Mã model để đếm: các cấu hình cùng model đếm là một. */
        String modelId() {
            return groupKey != null ? "g" + groupKey : "p" + key;
        }

        /** Tin không thuộc nhóm nào (pipeline có gom nhưng web tách ra). */
        Entry withoutGroup() {
            if (groupKey == null) return this;
            return new Entry(
                    key,
                    name,
                    brand,
                    categoryKey,
                    imageUrl,
                    minPrice,
                    maxPrice,
                    retailerCount,
                    priced,
                    observedAt,
                    searchText,
                    retailerKeys,
                    compactName,
                    filterSpecs,
                    null,
                    config,
                    displayUnit,
                    traits);
        }

        /** Tin trong một model: giá, số nhà bán và thời điểm cập nhật tính chung cho cả model. */
        Entry inGroup(long group, List<Entry> members) {
            return new Entry(
                    key,
                    name,
                    brand,
                    categoryKey,
                    imageUrl,
                    lowest(members, Entry::minPrice),
                    members.stream()
                            .map(Entry::maxPrice)
                            .filter(Objects::nonNull)
                            .max(Comparator.naturalOrder())
                            .orElse(null),
                    (int) members.stream()
                            .flatMapToLong(m -> Arrays.stream(m.retailerKeys()))
                            .distinct()
                            .count(),
                    members.stream().anyMatch(Entry::priced),
                    members.stream()
                            .map(Entry::observedAt)
                            .filter(Objects::nonNull)
                            .max(Comparator.naturalOrder())
                            .orElse(null),
                    searchText,
                    retailerKeys,
                    compactName,
                    filterSpecs,
                    group,
                    config,
                    displayUnit,
                    traits);
        }

        /** Giá của cả dòng máy lấy theo máy mới; chỉ khi không có máy mới nào có giá mới dùng giá máy trưng bày. */
        private static BigDecimal lowest(List<Entry> members, Function<Entry, BigDecimal> price) {
            Comparator<Entry> order =
                    Comparator.comparing(Entry::displayUnit).thenComparing(price, Comparator.naturalOrder());
            return members.stream()
                    .filter(m -> price.apply(m) != null)
                    .min(order)
                    .map(price)
                    .orElse(null);
        }
    }

    static final Category UNCATEGORIZED =
            new Category(CatalogLabels.UNCATEGORIZED_ID, null, CatalogLabels.UNCATEGORIZED_NAME, "store", null, 0);

    /** Giữ sản phẩm đầu tiên của mỗi model trong danh sách đã sắp xếp. */
    static List<Entry> onePerModel(List<Entry> sorted) {
        Set<Long> seen = new HashSet<>();
        return sorted.stream()
                .filter(e -> e.groupKey() == null || seen.add(e.groupKey()))
                .toList();
    }

    /**
     * {@code entries}: sản phẩm còn nơi bán, dùng cho danh sách, tìm kiếm và số đếm. {@code byKey}: mọi sản phẩm, để
     * mở theo mã. {@code newestListing}: tin cũ → tin mới nhất cùng nhà bán, cùng link. {@code listingsOfLink}: tin mới
     * nhất → mọi tin cùng link (cho lịch sử giá). {@code movedTo}: sản phẩm không còn nơi bán → sản phẩm đang giữ tin
     * mới nhất cùng link.
     */
    public record Snapshot(
            List<Entry> entries,
            Map<Long, Entry> byKey,
            Map<Long, Category> categoryByKey,
            Map<Long, Set<Long>> categoryKeys,
            List<Supplier> suppliers,
            Map<Long, List<Long>> groupMembers,
            Map<Long, List<Long>> familyMembers,
            Map<Long, List<ProductFamilies.Version>> skuFamilies,
            Set<String> siteImages,
            Map<String, Category> categoryByCode,
            Map<Long, Long> newestListing,
            Map<Long, List<Long>> listingsOfLink,
            Map<Long, Long> movedTo,
            Instant loadedAt) {
        /** Chào bán từ tin mới nhất của link (tin cũ cùng link chỉ còn trong lịch sử giá). */
        public boolean current(Offer offer) {
            Long key = CatalogRepository.key(offer.id());
            return key == null || !newestListing.containsKey(key);
        }

        /** Mọi tin cùng nhà bán, cùng link với tin này: lịch sử giá gộp lại thành một. */
        public List<Long> sameLink(long listingKey) {
            long newest = newestListing.getOrDefault(listingKey, listingKey);
            return listingsOfLink.getOrDefault(newest, List.of(listingKey));
        }

        /** Sản phẩm để mở: sản phẩm không còn nơi bán thì chuyển sang sản phẩm giữ tin mới nhất cùng link. */
        public long resolve(long productKey) {
            return movedTo.getOrDefault(productKey, productKey);
        }

        /** Danh mục của sản phẩm; chưa phân loại thì trả danh mục "Chưa phân loại". */
        Category category(Long categoryKey) {
            Category found = categoryKey == null ? null : categoryByKey.get(categoryKey);
            return found == null ? UNCATEGORIZED : found;
        }

        /** Danh mục gốc (cấp cao nhất) chứa danh mục của sản phẩm. */
        Category topCategory(Long categoryKey) {
            Category current = categoryKey == null ? null : categoryByKey.get(categoryKey);
            for (int depth = 0; current != null && current.parentId() != null && depth < 10; depth++) {
                Long parent = CatalogRepository.key(current.parentId());
                Category next = parent == null ? null : categoryByKey.get(parent);
                if (next == null || next.id().equals(current.id())) break;
                current = next;
            }
            return current == null ? UNCATEGORIZED : current;
        }

        public Set<Long> coveredKeys(long categoryKey) {
            return categoryKeys.getOrDefault(categoryKey, Set.of(categoryKey));
        }

        public List<Long> sameModel(long productKey) {
            Entry entry = byKey.get(productKey);
            if (entry == null || entry.groupKey() == null) return List.of(productKey);
            return groupMembers.getOrDefault(entry.groupKey(), List.of(productKey));
        }

        public List<Long> sameFamily(long productKey) {
            for (Long member : sameModel(productKey)) {
                List<Long> family = familyMembers.get(member);
                if (family != null) return family;
            }
            return List.of(productKey);
        }

        public ProductConfig modelConfig(long productKey) {
            return sameModel(productKey).stream()
                    .map(byKey::get)
                    .filter(Objects::nonNull)
                    .map(Entry::config)
                    .reduce(ProductConfig::merge)
                    .orElse(ProductConfig.UNKNOWN);
        }

        public int variantCount(long productKey) {
            if (sameFamily(productKey).size() < 2)
                return skuFamilies.getOrDefault(productKey, List.of()).size() > 1
                        ? skuFamilies.get(productKey).size()
                        : 1;
            List<ProductConfig> configs = sameFamily(productKey).stream()
                    .map(byKey::get)
                    .map(Entry::config)
                    .toList();
            return (int) configs.stream()
                    .map(ProductFamilies.variantKey(configs))
                    .distinct()
                    .count();
        }

        /** Ảnh của chính sản phẩm trước; chưa có mới mượn ảnh sản phẩm cùng model. */
        public String imageOfModel(long productKey) {
            Entry own = byKey.get(productKey);
            if (own != null && own.imageUrl() != null) return own.imageUrl();
            for (Long member : sameModel(productKey)) {
                Entry e = byKey.get(member);
                if (e != null && e.imageUrl() != null) return e.imageUrl();
            }
            return null;
        }
    }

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

    @EventListener(ApplicationReadyEvent.class)
    public void warmUp() {
        try {
            get();
        } catch (RuntimeException e) {
            log.warn("Chưa nạp được chỉ mục catalog khi khởi động, sẽ nạp ở lần truy cập đầu: {}", e.getMessage());
        }
    }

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
        Map<Long, Map<String, String>> specs = filterSpecs();
        List<IndexRow> rows = catalog.indexRows();
        Set<String> siteImages = siteImages(rows);
        List<Entry> all = rows.stream()
                .map(row -> entry(
                        row,
                        rowByKey.get(row.categoryKey()),
                        specs.getOrDefault(row.productKey(), Map.of()),
                        siteImages))
                .toList();
        // Sản phẩm không còn nơi bán (kể cả khi tin của nó đã bị tin mới cùng link thay) không lên danh sách, chỉ mở
        // được theo mã.
        List<Entry> products = all.stream().filter(e -> e.retailerCount() > 0).toList();
        Set<Long> listed = products.stream().map(Entry::key).collect(Collectors.toSet());

        Map<Long, Long> newestListing = new HashMap<>();
        Map<Long, List<Long>> listingsOfLink = new HashMap<>();
        Map<Long, Long> movedTo = new HashMap<>();
        for (CatalogRepository.Replaced r : catalog.replacedListings()) {
            newestListing.put(r.listingKey(), r.newestListingKey());
            listingsOfLink
                    .computeIfAbsent(r.newestListingKey(), k -> new ArrayList<>(List.of(k)))
                    .add(r.listingKey());
            if (!listed.contains(r.productKey()) && listed.contains(r.newestProductKey()))
                movedTo.putIfAbsent(r.productKey(), r.newestProductKey());
        }
        catalog.productsMovedByLink().forEach((from, to) -> {
            if (!listed.contains(from) && listed.contains(to)) movedTo.putIfAbsent(from, to);
        });

        List<List<Entry>> families = ProductFamilies.groups(products);
        Map<Long, List<Long>> familyMembers = new HashMap<>();
        for (List<Entry> family : families) {
            List<Long> keys = family.stream().map(Entry::key).toList();
            keys.forEach(key -> familyMembers.put(key, keys));
        }
        Map<Long, List<Entry>> groups = ModelGrouping.groups(products, families);
        Map<Long, Long> groupOf = new HashMap<>();
        groups.forEach((group, members) -> members.forEach(m -> groupOf.put(m.key(), group)));
        List<Entry> entries = products.stream()
                .map(e -> {
                    Long group = groupOf.get(e.key());
                    return group == null ? e.withoutGroup() : e.inGroup(group, groups.get(group));
                })
                .toList();
        Map<Long, List<Long>> groupMembers = new HashMap<>();
        groups.forEach((group, members) ->
                groupMembers.put(group, members.stream().map(Entry::key).toList()));
        Map<Long, Entry> byKey = Stream.concat(
                        entries.stream(),
                        all.stream().filter(e -> !listed.contains(e.key())).map(Entry::withoutGroup))
                .collect(Collectors.toMap(Entry::key, Function.identity()));
        Map<Long, List<ProductFamilies.Version>> skuFamilies = ProductFamilies.skuFamilies(
                entries,
                byKey,
                key -> byKey.get(key).groupKey() == null
                        ? List.of(key)
                        : groupMembers.getOrDefault(byKey.get(key).groupKey(), List.of(key)));

        CategoryTree categories = CategoryTree.of(categoryRows, entries);
        // Số sản phẩm đang hiển thị của nhà bán, đếm theo model như danh sách lọc theo nhà bán và trang nhà bán.
        List<Supplier> suppliers = catalog.retailers().stream()
                .map(r -> new Supplier(
                        Long.toString(r.key()),
                        r.code(),
                        CatalogLabels.retailerName(r.code()),
                        r.website(),
                        entries.stream()
                                .filter(e -> e.soldBy(r.key()))
                                .map(Entry::modelId)
                                .distinct()
                                .count()))
                .sorted(Comparator.comparing(Supplier::listingCount).reversed())
                .toList();
        Snapshot loaded = new Snapshot(
                entries,
                byKey,
                categories.byKey(),
                categories.coveredKeys(),
                suppliers,
                groupMembers,
                Map.copyOf(familyMembers),
                Map.copyOf(skuFamilies),
                siteImages,
                categories.byCode(),
                Map.copyOf(newestListing),
                Map.copyOf(listingsOfLink),
                Map.copyOf(movedTo),
                Instant.now());
        log.info(
                "Đã nạp chỉ mục catalog: {} sản phẩm còn nơi bán ({} ẩn, {} chuyển được sang sản phẩm mới), {} tin cũ"
                        + " cùng link, {} danh mục, {} nhà bán trong {} ms",
                entries.size(),
                all.size() - entries.size(),
                movedTo.size(),
                newestListing.size(),
                categories.byKey().size(),
                suppliers.size(),
                (System.nanoTime() - started) / 1_000_000);
        return loaded;
    }

    private Map<Long, Map<String, String>> filterSpecs() {
        List<String> names = Stream.of(SpecMatch.SPEC_NAMES, SpecMatch.LABEL_SPECS, SpecMatch.TRAIT_SPECS)
                .flatMap(specs -> specs.values().stream())
                .flatMap(List::stream)
                .toList();
        Map<Long, Map<String, String>> specs = new HashMap<>();
        for (SpecValue spec : catalog.filterSpecs(names))
            specs.computeIfAbsent(spec.productKey(), k -> new HashMap<>())
                    .merge(SpecMatch.filterOf(spec.name()), SpecMatch.compact(spec.value()), (a, b) -> a + " | " + b);
        return specs;
    }

    private static final int SITE_IMAGE_MIN_NAMES = 20;

    static Set<String> siteImages(List<IndexRow> rows) {
        Map<String, Set<String>> names = new HashMap<>();
        for (IndexRow row : rows)
            if (row.imageUrl() != null)
                names.computeIfAbsent(row.imageUrl(), k -> new HashSet<>()).add(Formats.normalize(row.name()));
        return names.entrySet().stream()
                .filter(e -> e.getValue().size() >= SITE_IMAGE_MIN_NAMES)
                .map(Map.Entry::getKey)
                .collect(Collectors.toUnmodifiableSet());
    }

    private static Entry entry(IndexRow row, CategoryRow category, Map<String, String> specs, Set<String> siteImages) {
        String categoryText = category == null
                ? CatalogLabels.UNCATEGORIZED_NAME
                : CatalogLabels.categoryName(category.code(), category.name()) + " " + category.name();
        String text = SearchMatcher.text(row.name(), (row.brand() == null ? "" : row.brand()) + " " + categoryText);
        ProductConfig config = ProductConfig.of(SpecMatch.compact(row.name()), specs);
        return new Entry(
                row.productKey(),
                row.name(),
                row.brand(),
                category == null ? null : row.categoryKey(),
                row.imageUrl() == null || siteImages.contains(row.imageUrl()) ? null : row.imageUrl(),
                row.minPrice(),
                row.maxPrice(),
                row.retailerCount(),
                row.priced(),
                row.observedAt(),
                text,
                row.retailerKeys(),
                SpecMatch.compact(row.name()),
                Map.copyOf(specs),
                row.groupKey(),
                config,
                row.displayOnly() || Offer.isDisplayUnitName(row.name()),
                ProductTraits.of(
                        row.name(),
                        category == null ? null : CatalogLabels.categoryName(category.code(), category.name()),
                        config,
                        ProductFamilies.gpu(row.name()),
                        specs.get("screen")));
    }
}
