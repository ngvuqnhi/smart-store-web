package vn.nhom05.smartstore.product.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import vn.nhom05.smartstore.product.dto.Brand;
import vn.nhom05.smartstore.product.dto.CatalogFacets;
import vn.nhom05.smartstore.product.dto.CatalogFilter;
import vn.nhom05.smartstore.product.dto.Category;
import vn.nhom05.smartstore.product.repository.CatalogRepository;
import vn.nhom05.smartstore.product.service.CatalogIndex.Entry;
import vn.nhom05.smartstore.product.service.CatalogIndex.Snapshot;
import vn.nhom05.smartstore.product.service.FilterProfiles.Facet;
import vn.nhom05.smartstore.product.service.FilterProfiles.Profile;

/** Áp bộ lọc lên sản phẩm và dựng danh sách bộ lọc kèm số model của từng lựa chọn. */
final class CatalogFiltering {
    /** Danh sách dài hơn mức này thì bỏ lựa chọn quá hiếm. */
    private static final int LONG_LIST = 12;

    private CatalogFiltering() {}

    /** Sản phẩm thỏa mọi bộ lọc cấu hình (hãng, RAM, ổ cứng, CPU, GPU, đặc điểm riêng của danh mục). */
    static boolean matches(Entry e, CatalogFilter f) {
        return (f.brand().isEmpty() || Brand.codeOf(e.brand()).equals(Brand.codeOf(f.brand())))
                && (f.ram() == null || f.ram().equals(e.config().ramGb()))
                && (f.storage() == null || f.storage().equals(e.config().storageGb()))
                && (f.cpu().isEmpty() || f.cpu().equals(e.config().cpu()))
                && (f.gpu().isEmpty() || f.gpu().equals(ProductFamilies.gpu(e.name())))
                && f.traits().entrySet().stream()
                        .allMatch(t -> t.getValue().equals(e.traits().get(t.getKey())));
    }

    /**
     * Bộ lọc của danh mục đang xem. Không chọn danh mục thì dùng bộ lọc của loại sản phẩm (hoặc danh mục) chiếm từ 60%
     * kết quả: gõ "màn hình" có bộ lọc màn hình dù màn hình nằm rải ở nhiều danh mục.
     */
    static Profile profileFor(Snapshot s, String category, List<Entry> entries) {
        if (category != null && !category.isBlank()) {
            Long key = CatalogRepository.key(category);
            Category found = key == null ? null : s.categoryByKey().get(key);
            return FilterProfiles.forCategory(found == null ? null : found.name());
        }
        Profile byKind =
                dominant(entries, e -> FilterProfiles.forKind(e.traits().get(ProductTraits.TYPE)));
        return byKind != FilterProfiles.DEFAULT
                ? byKind
                : dominant(
                        entries,
                        e -> FilterProfiles.forCategory(
                                s.category(e.categoryKey()).name()));
    }

    /**
     * Các bộ lọc của {@code profile} với lựa chọn và số model. Số của mỗi bộ lọc đếm trên {@code entriesFor(key)}: sản
     * phẩm thỏa các bộ lọc đang chọn khác, nên chọn lựa chọn nào thì ra đúng chừng ấy model. Bộ lọc không thu hẹp được
     * gì bị ẩn; bộ lọc đang chọn luôn hiện để bỏ chọn được, kể cả khi không thuộc danh mục này (đường dẫn cũ).
     */
    static CatalogFacets facets(
            Function<String, List<Entry>> entriesFor,
            Function<Entry, List<String>> suppliersOf,
            Profile profile,
            CatalogFilter filters,
            Map<String, String> brandNames,
            Map<String, String> supplierNames) {
        List<String> keys = new ArrayList<>(profile.facets());
        for (String key : FilterProfiles.FACETS.keySet())
            if (!keys.contains(key) && !filters.value(key).isEmpty()) keys.add(keys.size() - 1, key);
        List<CatalogFacets.Facet> facets = new ArrayList<>();
        for (String key : keys) {
            Facet facet = FilterProfiles.FACETS.get(key);
            Function<String, String> label =
                    switch (key) {
                        case FilterProfiles.BRAND -> v -> brandNames.getOrDefault(v, v);
                        case FilterProfiles.SUPPLIER -> v -> supplierNames.getOrDefault(v, v);
                        default -> facet::optionLabel;
                    };
            String selected = key.equals(FilterProfiles.BRAND) ? Brand.codeOf(filters.value(key)) : filters.value(key);
            List<Entry> entries = entriesFor.apply(key);
            long totalModels = entries.stream().map(Entry::modelId).distinct().count();
            List<CatalogFacets.Option> options = options(entries, key, label, selected, totalModels, suppliersOf);
            boolean useless = options.isEmpty()
                    || (options.size() == 1 && options.getFirst().count() >= totalModels);
            if (useless && selected.isEmpty()) continue;
            options.sort(optionOrder(facet));
            facets.add(
                    new CatalogFacets.Facet(key, profile.label(facet), facet.allLabel(), options, !selected.isEmpty()));
        }
        return new CatalogFacets(profile.name(), facets, profile.prices());
    }

    private static List<CatalogFacets.Option> options(
            List<Entry> entries,
            String key,
            Function<String, String> label,
            String selected,
            long totalModels,
            Function<Entry, List<String>> suppliersOf) {
        Map<String, Set<String>> models = new HashMap<>();
        for (Entry e : entries)
            for (String value : key.equals(FilterProfiles.SUPPLIER) ? suppliersOf.apply(e) : values(key, e))
                models.computeIfAbsent(value, v -> new HashSet<>()).add(e.modelId());
        List<CatalogFacets.Option> options = new ArrayList<>();
        for (var value : models.entrySet())
            options.add(new CatalogFacets.Option(
                    value.getKey(),
                    label.apply(value.getKey()),
                    value.getValue().size(),
                    value.getKey().equals(selected)));
        // Lựa chọn quá hiếm thường là tên ghi lạ hoặc đọc nhầm. Công suất nguồn ghi rõ "1600W" trên tên nên giữ cả mức
        // ít sản phẩm.
        long rare = Math.max(2, totalModels / 200);
        if (options.size() > LONG_LIST && !key.equals(ProductTraits.WATT))
            options.removeIf(o -> o.count() < rare && !o.selected());
        if (!selected.isEmpty() && options.stream().noneMatch(CatalogFacets.Option::selected))
            options.add(new CatalogFacets.Option(selected, label.apply(selected), 0, true));
        return options;
    }

    /** Mã các nhà bán đang bán sản phẩm. */
    static List<String> suppliers(Entry e) {
        return Arrays.stream(e.retailerKeys()).mapToObj(Long::toString).toList();
    }

    private static List<String> values(String key, Entry e) {
        return switch (key) {
            case FilterProfiles.BRAND -> {
                String code = Brand.codeOf(e.brand());
                yield code.isEmpty() ? List.of() : List.of(code);
            }
            case FilterProfiles.SUPPLIER -> suppliers(e);
            default -> {
                String value = e.traits().get(key);
                yield value == null ? List.of() : List.of(value);
            }
        };
    }

    private static Comparator<CatalogFacets.Option> optionOrder(Facet facet) {
        return switch (facet.order()) {
            case NUMBER -> Comparator.comparingDouble(o -> number(o.value()));
            case FIXED -> {
                List<String> order = FilterProfiles.FIXED_ORDER.getOrDefault(facet.key(), List.of());
                yield Comparator.comparingInt(
                        o -> order.indexOf(o.value()) < 0 ? Integer.MAX_VALUE : order.indexOf(o.value()));
            }
            case COUNT -> Comparator.comparingLong(CatalogFacets.Option::count)
                    .reversed()
                    .thenComparing(CatalogFacets.Option::label, String.CASE_INSENSITIVE_ORDER);
        };
    }

    private static double number(String value) {
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException e) {
            return Double.MAX_VALUE;
        }
    }

    private static Profile dominant(List<Entry> entries, Function<Entry, Profile> of) {
        return entries.stream()
                .map(of)
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()))
                .entrySet()
                .stream()
                .filter(c -> c.getKey() != FilterProfiles.DEFAULT && c.getValue() * 10 >= entries.size() * 6L)
                .map(Map.Entry::getKey)
                .findFirst()
                .orElse(FilterProfiles.DEFAULT);
    }
}
