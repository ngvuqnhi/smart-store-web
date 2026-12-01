package vn.nhom05.smartstore.product.service;

import java.math.BigDecimal;
import java.time.Instant;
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

/**
 * Bản tóm tắt catalog trong bộ nhớ (mỗi sản phẩm vài trường, ~vài MB cho 30 nghìn sản phẩm) để tìm kiếm không dấu,
 * lọc, sắp xếp và đếm trong vài mili giây thay vì quét database mỗi lần. Chi tiết sản phẩm vẫn đọc từ database.
 * Pipeline nạp dữ liệu theo đợt, nên bản tóm tắt được làm mới định kỳ (app.catalog-refresh, mặc định 10 phút).
 */
@Component
public class CatalogIndex {
    private static final Logger log = LoggerFactory.getLogger(CatalogIndex.class);

    /**
     * Một sản phẩm đang bán. searchText: tên, thương hiệu, danh mục đã bỏ dấu để tìm kiếm. compactName: tên đã bỏ dấu và
     * khoảng trắng thừa; filterSpecs: bộ lọc đề xuất (ram, storage) → giá trị thông số cùng dạng, nối bằng " | ".
     * groupKey: product_group_key, các sản phẩm cùng model ở các nhà bán (pipeline tạo một sản phẩm cho mỗi trang nhà
     * bán). minPrice, maxPrice, retailerCount, inStock, observedAt tính trên cả nhóm để thẻ, sắp xếp và lọc khớp bảng so
     * sánh giá; retailerKeys chỉ gồm nhà bán của chính sản phẩm (trang nhà bán). config: RAM, ổ cứng, CPU đọc được, để chỉ
     * so giá các tin cùng cấu hình và lọc đề xuất. buyablePrice: giá thấp nhất trong các chào bán mua được (còn hàng hoặc
     * sắp hết), null nếu không có; cùng phạm vi nhóm như minPrice.
     */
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

        /** Giá trên thẻ: chào bán mua được rẻ nhất, không có thì giá thấp nhất (giống Offer.BEST). Dùng để sắp xếp. */
        public BigDecimal shownPrice() {
            return buyablePrice != null ? buyablePrice : minPrice;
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
            Map<Long, Set<Long>> categoryKeys,
            List<Supplier> suppliers,
            Map<Long, List<Long>> groupMembers,
            Set<String> siteImages,
            Map<String, Category> categoryByCode,
            Instant loadedAt) {
        /**
         * Các khóa danh mục mà mục này bao gồm: các danh mục cùng tên (gộp) và danh mục con của chúng. Khóa lạ: chính nó.
         */
        public Set<Long> coveredKeys(long categoryKey) {
            return categoryKeys.getOrDefault(categoryKey, Set.of(categoryKey));
        }

        /** Các sản phẩm cùng model với sản phẩm này (gồm cả nó), theo product_group_key. */
        public List<Long> sameModel(long productKey) {
            Entry entry = byKey.get(productKey);
            if (entry == null || entry.groupKey() == null) return List.of(productKey);
            return groupMembers.getOrDefault(entry.groupKey(), List.of(productKey));
        }

        /** Ảnh của sản phẩm, hoặc của tin cùng model khi nó không có ảnh (FPT Shop chỉ có logo trang). */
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

    /** Nạp sẵn ngay khi ứng dụng chạy xong, để người truy cập đầu tiên không phải chờ (vài giây với database dùng chung). */
    @EventListener(ApplicationReadyEvent.class)
    public void warmUp() {
        // Qua get() để request đến trong lúc đang nạp chờ chung lần nạp này thay vì nạp thêm một lần nữa.
        try {
            get();
        } catch (RuntimeException e) {
            log.warn("Chưa nạp được chỉ mục catalog khi khởi động, sẽ nạp ở lần truy cập đầu: {}", e.getMessage());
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
        // Gom theo product_group_key: mỗi sản phẩm mang giá/nhà bán/tình trạng của cả nhóm cùng model. Nhóm có một nhà
        // bán xuất hiện hai lần là gom nhầm nhiều model/cấu hình (dữ liệu 21/11: "HP EliteBook 6 G1i" gom 35 sản phẩm,
        // ThinkPad T14s lẫn Gen 6 và Gen 7): tách theo mã máy đầy đủ trong tên (ModelCodes), phần không tách được thì
        // hiển thị riêng như chưa có nhóm. Nhóm tách ra mang khóa âm để không trùng product_group_key.
        // Một nhà bán đăng cùng một sản phẩm nhiều lần, trùng tên tuyệt đối (Phong Vũ: 25 SKU "Màn hình LCD ASUS
        // VY249HGR..." là từng máy trưng bày/demo, giá khác nhau): coi là một sản phẩm, không phải nhiều model.
        Map<Long, List<Entry>> byGroup =
                products.stream().filter(e -> e.groupKey() != null).collect(Collectors.groupingBy(Entry::groupKey));
        Map<Long, List<Entry>> groups = new HashMap<>();
        byGroup.forEach((group, members) -> {
            if (members.size() < 2) return;
            // Cùng product_group_key nhưng khác cấu hình (RAM 8GB và 16GB của cùng dòng máy): mỗi cấu hình một nhóm,
            // tin
            // không rõ cấu hình thì hiển thị riêng, để chỉ so giá và mượn thông số giữa các tin cùng cấu hình.
            List<List<Entry>> parts = ProductConfig.partition(members, Entry::config);
            int[] next = {0};
            for (List<Entry> part : parts) {
                if (part.size() < 2) continue;
                if (oneModelPerRetailer(part)) {
                    groups.put(parts.size() == 1 ? group : -(group * 1000 + ++next[0]), part);
                    continue;
                }
                // Tách theo mã máy trên một đại diện cho mỗi nhóm tin trùng tên, rồi trả lại đủ các tin trùng.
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
        // Tin trùng tên chưa thuộc nhóm nào (pipeline không gom, hoặc nhóm bị tách): gom riêng, khóa âm khác dải trên.
        long duplicateGroup = DUPLICATE_GROUPS;
        for (List<Entry> same : products.stream()
                .filter(e -> !groupOf.containsKey(e.key()))
                .collect(Collectors.groupingBy(CatalogIndex::listingIdentity, LinkedHashMap::new, Collectors.toList()))
                .values()) {
            if (same.size() < 2) continue;
            long key = --duplicateGroup;
            groups.put(key, same);
            same.forEach(m -> groupOf.put(m.key(), key));
        }
        List<Entry> entries = products.stream()
                .map(e -> groupOf.containsKey(e.key())
                        ? withGroup(e, groupOf.get(e.key()), groups.get(groupOf.get(e.key())))
                        : ungrouped(e))
                .toList();
        Map<Long, List<Long>> groupMembers = new HashMap<>();
        groups.forEach((group, members) ->
                groupMembers.put(group, members.stream().map(Entry::key).toList()));

        Map<Long, List<Long>> children = categoryRows.stream()
                .filter(c -> c.parentKey() != null)
                .collect(Collectors.groupingBy(
                        CategoryRow::parentKey, Collectors.mapping(CategoryRow::key, Collectors.toList())));
        // Pipeline có hai bộ danh mục cùng tồn tại (danh mục cấu hình và danh mục gốc của nhà bán), nhiều mục trùng tên
        // tiếng Việt (computer_components và components đều là "Linh kiện máy tính"; computer_monitors và monitor là
        // "Màn hình"). Gộp các mục cùng tên thành một, đại diện bằng khóa nhỏ nhất; lọc theo mục gộp gồm mọi danh mục
        // cùng tên và danh mục con của chúng.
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
        // Mã danh mục của pipeline (laptop, computer_monitors...) → mục đã gộp; mã ổn định hơn khóa (khóa đổi sau mỗi
        // lần
        // nạp lại) nên hồ sơ sở thích lưu mã.
        Map<String, Category> categoryByCode = new HashMap<>();
        for (List<CategoryRow> same : byName.values()) {
            long first = canonical.get(same.getFirst().key());
            Set<Long> covered = new HashSet<>(members.get(first));
            for (CategoryRow row : same)
                for (Long child : children.getOrDefault(row.key(), List.of()))
                    covered.addAll(members.getOrDefault(canonical.getOrDefault(child, child), List.of(child)));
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
                entries.stream().collect(Collectors.toMap(Entry::key, Function.identity())),
                categories,
                categoryKeys,
                suppliers,
                groupMembers,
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

    /** Thông số RAM/ổ cứng của mọi sản phẩm đang bán, theo sản phẩm và bộ lọc. */
    private Map<Long, Map<String, String>> filterSpecs() {
        List<String> names =
                SpecMatch.SPEC_NAMES.values().stream().flatMap(List::stream).toList();
        Map<Long, Map<String, String>> specs = new HashMap<>();
        for (SpecValue spec : catalog.filterSpecs(names))
            specs.computeIfAbsent(spec.productKey(), k -> new HashMap<>())
                    .merge(SpecMatch.filterOf(spec.name()), SpecMatch.compact(spec.value()), (a, b) -> a + " | " + b);
        return specs;
    }

    /** Ảnh dùng chung cho từ chừng này sản phẩm khác tên trở lên là ảnh của trang web, không phải ảnh sản phẩm. */
    private static final int SITE_IMAGE_MIN_NAMES = 20;

    /**
     * Logo, banner mà crawler lấy nhầm làm ảnh sản phẩm: FPT Shop (dữ liệu 01/11) gắn logo trang cho 130 sản phẩm và banner
     * đầu trang cho 65 sản phẩm. Ảnh chung của các biến thể màu (iPhone) chỉ vài sản phẩm nên không bị tính.
     */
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
                // Danh mục đã ngừng dùng (không có trong categories) coi như chưa phân loại, để thẻ và bộ lọc khớp
                // nhau.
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

    /** Số model (sản phẩm cùng product_group_key tính là một) thuộc các danh mục này, khớp số thẻ trên trang danh sách. */
    private static long modelsIn(List<Entry> entries, Set<Long> categoryKeys) {
        Set<Long> groups = new HashSet<>();
        long count = 0;
        for (Entry e : entries) {
            if (e.categoryKey() == null || !categoryKeys.contains(e.categoryKey())) continue;
            if (e.groupKey() == null || groups.add(e.groupKey())) count++;
        }
        return count;
    }

    /** Khóa âm cho nhóm tin trùng tên chưa có nhóm, xa dải khóa tách nhóm -(group*1000+i+1). */
    private static final long DUPLICATE_GROUPS = -1_000_000_000_000L;

    /** Cùng nhà bán và cùng tên (không phân biệt hoa thường, dấu cách): cùng một sản phẩm đăng nhiều lần. */
    private static String listingIdentity(Entry e) {
        return Arrays.toString(e.retailerKeys()) + "|"
                + Formats.normalize(e.name()).replaceAll("\\s+", " ").trim();
    }

    /** Mỗi nhà bán có tối đa một sản phẩm trong nhóm (các tin trùng tên của một nhà bán tính là một). */
    private static boolean oneModelPerRetailer(List<Entry> members) {
        Map<Long, Set<String>> names = new HashMap<>();
        for (Entry m : members)
            for (long retailer : m.retailerKeys())
                names.computeIfAbsent(retailer, r -> new HashSet<>()).add(listingIdentity(m));
        return names.values().stream().allMatch(same -> same.size() == 1);
    }

    /** Sản phẩm của nhóm không dùng được: hiển thị riêng như chưa có nhóm. */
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

    /** Giá thấp/cao nhất, số nhà bán, còn hàng và lần ghi nhận mới nhất của cả nhóm cùng model. */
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
}
