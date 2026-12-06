package vn.nhom05.smartstore.product.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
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
import vn.nhom05.smartstore.product.dto.Supplier;
import vn.nhom05.smartstore.product.repository.CatalogRepository;
import vn.nhom05.smartstore.product.repository.CatalogRepository.CategoryRow;
import vn.nhom05.smartstore.product.repository.CatalogRepository.IndexRow;
import vn.nhom05.smartstore.product.repository.CatalogRepository.SpecValue;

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
            boolean inStock,
            Instant observedAt,
            String searchText,
            long[] retailerKeys,
            String compactName,
            Map<String, String> filterSpecs,
            Long groupKey,
            ProductConfig config,
            BigDecimal buyablePrice) {
        public String id() {
            return Long.toString(key);
        }

        public BigDecimal shownPrice() {
            return buyablePrice != null ? buyablePrice : minPrice;
        }

        public boolean soldBy(long retailerKey) {
            return Arrays.binarySearch(retailerKeys, retailerKey) >= 0;
        }
    }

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
            Instant loadedAt) {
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

        public String imageOfModel(long productKey) {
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
        List<Entry> products = rows.stream()
                .map(row -> entry(
                        row,
                        rowByKey.get(row.categoryKey()),
                        specs.getOrDefault(row.productKey(), Map.of()),
                        siteImages))
                .toList();
        // Gom theo product_group_key; tách nhóm khi cấu hình mâu thuẫn. Nhóm có nhiều tin ở một nhà bán hoặc ghi khác
        // kích thước màn hình, kết nối chỉ giữ các tin trùng mã máy.
        Map<Long, List<Entry>> byGroup =
                products.stream().filter(e -> e.groupKey() != null).collect(Collectors.groupingBy(Entry::groupKey));
        Map<Long, List<Entry>> groups = new HashMap<>();
        byGroup.forEach((group, members) -> {
            if (members.size() < 2) return;
            List<List<Entry>> parts = ProductConfig.partition(members, Entry::config);
            int[] next = {0};
            for (List<Entry> part : parts) {
                if (part.size() < 2) continue;
                if (oneModelPerRetailer(part) && !mixesScreenOrNetwork(part)) {
                    groups.put(parts.size() == 1 ? group : -(group * 1000 + ++next[0]), part);
                    continue;
                }
                Map<String, List<Entry>> duplicates = part.stream()
                        .collect(Collectors.groupingBy(
                                CatalogIndex::listingIdentity, LinkedHashMap::new, Collectors.toList()));
                Map<Long, List<Entry>> byRepresentative = new HashMap<>();
                duplicates
                        .values()
                        .forEach(same -> byRepresentative.put(same.getFirst().key(), same));
                List<List<Long>> models = ModelCodes.sameModel(duplicates.values().stream()
                        .map(List::getFirst)
                        .map(m -> new ModelCodes.Item(m.key(), m.name(), m.retailerKeys()))
                        .toList());
                for (List<Long> keys : models) {
                    List<Entry> model = keys.stream()
                            .flatMap(key -> byRepresentative.get(key).stream())
                            .toList();
                    if (model.size() > 1 && oneModelPerRetailer(model)) groups.put(-(group * 1000 + ++next[0]), model);
                }
            }
        });
        Map<Long, Long> groupOf = new HashMap<>();
        groups.forEach((group, members) -> members.forEach(m -> groupOf.put(m.key(), group)));
        long duplicateGroup = DUPLICATE_GROUPS;
        for (List<Entry> same : products.stream()
                .filter(e -> !groupOf.containsKey(e.key()))
                .collect(Collectors.groupingBy(CatalogIndex::listingIdentity, LinkedHashMap::new, Collectors.toList()))
                .values()) {
            if (same.size() < 2) continue;
            for (List<Entry> part : ProductConfig.partition(same, Entry::config)) {
                if (part.size() < 2) continue;
                long key = --duplicateGroup;
                groups.put(key, part);
                part.forEach(m -> groupOf.put(m.key(), key));
            }
        }
        Map<Long, List<Long>> familyMembers = new HashMap<>();
        List<List<Entry>> families = ProductFamilies.groups(products);
        for (List<Entry> family : families) {
            List<Long> keys = family.stream().map(Entry::key).toList();
            keys.forEach(key -> familyMembers.put(key, keys));
        }
        // Phiên bản đã tách rõ chỉ ở lại nhóm của pipeline khi mọi tin trong nhóm ghi cùng dung lượng, CPU, GPU và
        // không
        // ghi khác kích thước màn hình hay kết nối.
        if (!familyMembers.isEmpty()) {
            groups.replaceAll((key, group) -> group.stream()
                    .filter(e -> !familyMembers.containsKey(e.key()) || sameVariant(e, group))
                    .toList());
            groups.values().removeIf(group -> group.size() < 2);
            Map<Long, Long> memberGroup = new HashMap<>();
            groups.forEach((key, group) -> group.forEach(m -> memberGroup.put(m.key(), key)));
            for (List<Entry> family : families) {
                for (List<Entry> variant : family.stream()
                        .collect(Collectors.groupingBy(Entry::config))
                        .values()) {
                    List<Entry> loose = variant.stream()
                            .filter(m -> !memberGroup.containsKey(m.key()))
                            .toList();
                    Set<Long> existing = variant.stream()
                            .map(m -> memberGroup.get(m.key()))
                            .filter(Objects::nonNull)
                            .collect(Collectors.toSet());
                    if (loose.isEmpty()) continue;
                    if (existing.size() == 1) {
                        Long key = existing.iterator().next();
                        List<Entry> merged = new ArrayList<>(groups.get(key));
                        merged.addAll(loose);
                        groups.put(key, merged);
                    } else if (existing.isEmpty() && loose.size() > 1) groups.put(--duplicateGroup, loose);
                }
            }
            groupOf.clear();
            groups.forEach((group, members) -> members.forEach(m -> groupOf.put(m.key(), group)));
        }
        List<Entry> entries = products.stream()
                .map(e -> groupOf.containsKey(e.key())
                        ? withGroup(e, groupOf.get(e.key()), groups.get(groupOf.get(e.key())))
                        : ungrouped(e))
                .toList();
        Map<Long, List<Long>> groupMembers = new HashMap<>();
        groups.forEach((group, members) ->
                groupMembers.put(group, members.stream().map(Entry::key).toList()));
        Map<Long, Entry> byKey = entries.stream().collect(Collectors.toMap(Entry::key, Function.identity()));
        Map<Long, List<ProductFamilies.Version>> skuFamilies = ProductFamilies.skuFamilies(
                entries,
                byKey,
                key -> byKey.get(key).groupKey() == null
                        ? List.of(key)
                        : groupMembers.getOrDefault(byKey.get(key).groupKey(), List.of(key)));

        Map<Long, List<Long>> children = categoryRows.stream()
                .filter(c -> c.parentKey() != null)
                .collect(Collectors.groupingBy(
                        CategoryRow::parentKey, Collectors.mapping(CategoryRow::key, Collectors.toList())));
        Map<String, List<CategoryRow>> byName = new LinkedHashMap<>();
        for (CategoryRow row : categoryRows)
            byName.computeIfAbsent(
                            Formats.normalize(CatalogLabels.categoryName(row.code(), row.name())),
                            n -> new ArrayList<>())
                    .add(row);
        Map<Long, Long> canonical = new HashMap<>();
        for (List<CategoryRow> same : byName.values()) {
            long first = same.stream().mapToLong(CategoryRow::key).min().orElseThrow();
            for (CategoryRow row : same) canonical.put(row.key(), first);
        }
        Map<Long, List<Long>> members = new HashMap<>();
        canonical.forEach((key, first) ->
                members.computeIfAbsent(first, k -> new ArrayList<>()).add(key));
        Map<Long, Set<Long>> categoryKeys = new HashMap<>();
        Map<Long, Category> categories = new HashMap<>();
        Map<String, Category> categoryByCode = new HashMap<>();
        for (List<CategoryRow> same : byName.values()) {
            long first = canonical.get(same.getFirst().key());
            Set<Long> covered = new HashSet<>();
            var pending = new ArrayDeque<>(members.get(first));
            while (!pending.isEmpty()) {
                long key = pending.removeFirst();
                if (!covered.add(key)) continue;
                pending.addAll(members.getOrDefault(canonical.getOrDefault(key, key), List.of()));
                pending.addAll(children.getOrDefault(key, List.of()));
            }
            Set<Long> frozen = Set.copyOf(covered);
            long count = modelsIn(entries, frozen);
            CategoryRow main =
                    same.stream().filter(row -> row.key() == first).findFirst().orElseThrow();
            Long parent = same.stream()
                    .map(CategoryRow::parentKey)
                    .filter(Objects::nonNull)
                    .findFirst()
                    .map(key -> canonical.getOrDefault(key, key))
                    .orElse(null);
            Category category = new Category(
                    Long.toString(first),
                    main.code(),
                    CatalogLabels.categoryName(main.code(), main.name()),
                    CatalogLabels.categoryIcon(main.code()),
                    parent == null ? null : Long.toString(parent),
                    count);
            for (CategoryRow row : same) {
                categories.put(row.key(), category);
                categoryKeys.put(row.key(), frozen);
                if (row.code() != null) categoryByCode.put(row.code(), category);
            }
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
                byKey,
                categories,
                categoryKeys,
                suppliers,
                groupMembers,
                Map.copyOf(familyMembers),
                Map.copyOf(skuFamilies),
                siteImages,
                categoryByCode,
                Instant.now());
        log.info(
                "Đã nạp chỉ mục catalog: {} sản phẩm, {} danh mục, {} nhà bán trong {} ms",
                entries.size(),
                categories.size(),
                suppliers.size(),
                (System.nanoTime() - started) / 1_000_000);
        return loaded;
    }

    private Map<Long, Map<String, String>> filterSpecs() {
        List<String> names = Stream.concat(
                        SpecMatch.SPEC_NAMES.values().stream(), SpecMatch.LABEL_SPECS.values().stream())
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
        String text = String.join(" ", row.name(), row.brand() == null ? "" : row.brand(), categoryText);
        return new Entry(
                row.productKey(),
                row.name(),
                row.brand(),
                category == null ? null : row.categoryKey(),
                row.imageUrl() == null || siteImages.contains(row.imageUrl()) ? null : row.imageUrl(),
                row.minPrice(),
                row.maxPrice(),
                row.retailerCount(),
                row.inStock(),
                row.observedAt(),
                Formats.normalize(text),
                row.retailerKeys(),
                SpecMatch.compact(row.name()),
                Map.copyOf(specs),
                row.groupKey(),
                ProductConfig.of(SpecMatch.compact(row.name()), specs),
                row.buyablePrice());
    }

    private static long modelsIn(List<Entry> entries, Set<Long> categoryKeys) {
        Set<Long> groups = new HashSet<>();
        long count = 0;
        for (Entry e : entries) {
            if (e.categoryKey() == null || !categoryKeys.contains(e.categoryKey())) continue;
            if (e.groupKey() == null || groups.add(e.groupKey())) count++;
        }
        return count;
    }

    private static final long DUPLICATE_GROUPS = -1_000_000_000_000L;

    private static String listingIdentity(Entry e) {
        return Arrays.toString(e.retailerKeys()) + "|"
                + Formats.normalize(e.name()).replaceAll("\\s+", " ").trim();
    }

    private static boolean oneModelPerRetailer(List<Entry> members) {
        Map<Long, Set<String>> names = new HashMap<>();
        for (Entry m : members)
            for (long retailer : m.retailerKeys())
                names.computeIfAbsent(retailer, r -> new HashSet<>()).add(listingIdentity(m));
        return names.values().stream().allMatch(same -> same.size() == 1);
    }

    private static boolean mixesScreenOrNetwork(List<Entry> members) {
        return members.stream()
                .anyMatch(a -> members.stream().anyMatch(b -> a.config().conflictsInScreenOrNetwork(b.config())));
    }

    private static Entry ungrouped(Entry e) {
        if (e.groupKey() == null) return e;
        return new Entry(
                e.key(),
                e.name(),
                e.brand(),
                e.categoryKey(),
                e.imageUrl(),
                e.minPrice(),
                e.maxPrice(),
                e.retailerCount(),
                e.inStock(),
                e.observedAt(),
                e.searchText(),
                e.retailerKeys(),
                e.compactName(),
                e.filterSpecs(),
                null,
                e.config(),
                e.buyablePrice());
    }

    private static Entry withGroup(Entry e, long group, List<Entry> members) {
        return new Entry(
                e.key(),
                e.name(),
                e.brand(),
                e.categoryKey(),
                e.imageUrl(),
                members.stream()
                        .map(Entry::minPrice)
                        .filter(Objects::nonNull)
                        .min(Comparator.naturalOrder())
                        .orElse(null),
                members.stream()
                        .map(Entry::maxPrice)
                        .filter(Objects::nonNull)
                        .max(Comparator.naturalOrder())
                        .orElse(null),
                (int) members.stream()
                        .flatMapToLong(m -> Arrays.stream(m.retailerKeys()))
                        .distinct()
                        .count(),
                members.stream().anyMatch(Entry::inStock),
                members.stream()
                        .map(Entry::observedAt)
                        .filter(Objects::nonNull)
                        .max(Comparator.naturalOrder())
                        .orElse(null),
                e.searchText(),
                e.retailerKeys(),
                e.compactName(),
                e.filterSpecs(),
                group,
                e.config(),
                members.stream()
                        .map(Entry::buyablePrice)
                        .filter(Objects::nonNull)
                        .min(Comparator.naturalOrder())
                        .orElse(null));
    }

    private static boolean sameVariant(Entry e, List<Entry> group) {
        ProductConfig c = e.config();
        String gpu = ProductFamilies.gpu(e.name());
        return group.stream()
                .allMatch(m -> stated(c.ramGb(), m.config().ramGb())
                        && stated(c.storageGb(), m.config().storageGb())
                        && stated(c.cpu(), m.config().cpu())
                        && stated(gpu, ProductFamilies.gpu(m.name()))
                        && !c.conflictsInScreenOrNetwork(m.config()));
    }

    private static boolean stated(Object value, Object other) {
        return value == null || value.equals(other);
    }
}
