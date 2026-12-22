package vn.nhom05.smartstore.product.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import org.springframework.stereotype.Component;
import vn.nhom05.smartstore.common.Formats;
import vn.nhom05.smartstore.product.dto.Comparison;
import vn.nhom05.smartstore.product.dto.Product;
import vn.nhom05.smartstore.product.dto.Spec;
import vn.nhom05.smartstore.product.repository.CatalogRepository;
import vn.nhom05.smartstore.product.service.CatalogIndex.Entry;

/**
 * So sánh tối đa {@link Comparison#MAX_PRODUCTS} sản phẩm: cấu hình chính rồi thông số nhà bán theo nhóm. Thông số cùng
 * tên ghép một dòng; trong nhóm, thông số mọi sản phẩm cùng có xếp trước.
 */
@Component
class ProductComparison {
    private static final String MAIN_GROUP = "Cấu hình chính";
    /** Nhà bán đặt tên khác nhau cho cùng một thông số; so sánh ghép chung một dòng. */
    private static final Map<String, String> SAME_SPEC = Map.ofEntries(
            Map.entry("chip do hoa", "card do hoa"),
            Map.entry("card man hinh", "card do hoa"),
            Map.entry("gpu", "card do hoa"),
            Map.entry("dung luong ram", "ram"),
            Map.entry("bo nho ram", "ram"),
            Map.entry("bo vi xu ly", "cpu"),
            Map.entry("vi xu ly", "cpu"),
            Map.entry("dung luong o cung", "o cung"));

    private final CatalogIndex index;
    private final ProductDetails details;

    ProductComparison(CatalogIndex index, ProductDetails details) {
        this.index = index;
        this.details = details;
    }

    Comparison compare(List<String> ids) {
        List<String> unique = ids.stream()
                .map(String::trim)
                .filter(id -> !id.isEmpty())
                .map(id -> {
                    Long key = CatalogRepository.key(id);
                    return key == null ? id : Long.toString(key);
                })
                .distinct()
                .toList();
        // Hai mã cùng model (cùng sản phẩm, khác nhà bán) chỉ chiếm một cột: giá từng nhà bán đã có trong một cột.
        CatalogIndex.Snapshot s = index.get();
        Set<Long> seen = new HashSet<>();
        unique = unique.stream()
                .filter(id -> {
                    Long key = CatalogRepository.key(id);
                    if (key == null) return true;
                    List<Long> model = s.sameModel(s.resolve(key));
                    boolean fresh = !seen.contains(key) && model.stream().noneMatch(seen::contains);
                    seen.addAll(model);
                    seen.add(key);
                    return fresh;
                })
                .toList();
        List<Product> products = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (String id : unique.subList(0, Math.min(Comparison.MAX_PRODUCTS, unique.size())))
            details.find(id).ifPresentOrElse(products::add, () -> missing.add(id));
        List<Comparison.Column> columns =
                products.stream().map(ProductComparison::column).toList();
        List<Comparison.Row> rows = new ArrayList<>();
        List<ProductConfig> configs = products.stream().map(this::config).toList();
        addRow(rows, MAIN_GROUP, "RAM", values(configs, ProductConfig::ramGb));
        addRow(rows, MAIN_GROUP, "Ổ cứng / bộ nhớ trong", values(configs, ProductConfig::storageGb));
        addSpecRows(rows, products);
        boolean mixed = columns.stream()
                        .map(Comparison.Column::topCategoryId)
                        .distinct()
                        .count()
                > 1;
        return new Comparison(columns, rows, missing, unique.size() > Comparison.MAX_PRODUCTS, mixed);
    }

    private static Comparison.Column column(Product p) {
        return new Comparison.Column(
                p.id(),
                p.name(),
                p.brand(),
                p.categoryName(),
                p.topCategoryId(),
                p.topCategoryName(),
                p.icon(),
                p.images().isEmpty() ? null : p.images().getFirst(),
                p.retailerCount(),
                p.bestOffer(),
                p.specsFrom());
    }

    private ProductConfig config(Product p) {
        Long key = CatalogRepository.key(p.id());
        Entry entry = key == null ? null : index.get().byKey().get(key);
        return entry == null ? ProductConfig.UNKNOWN : entry.config();
    }

    private static List<String> values(List<ProductConfig> configs, Function<ProductConfig, Integer> gigabytes) {
        return configs.stream().map(c -> Formats.capacity(gigabytes.apply(c))).toList();
    }

    private static void addSpecRows(List<Comparison.Row> rows, List<Product> products) {
        Map<String, String> labels = new LinkedHashMap<>();
        List<Map<String, String>> byProduct = new ArrayList<>();
        for (Product p : products) {
            Map<String, String> values = new LinkedHashMap<>();
            for (Spec spec : p.specs()) {
                String key = SpecGroups.key(spec.name());
                key = SAME_SPEC.getOrDefault(key, key);
                if (key.isEmpty() || spec.value() == null || spec.value().isBlank()) continue;
                labels.putIfAbsent(key, spec.name());
                values.putIfAbsent(key, spec.value());
            }
            byProduct.add(values);
        }
        List<String> keys = new ArrayList<>(labels.keySet());
        keys.sort(Comparator.comparingInt(SpecGroups::of)
                .thenComparing(Comparator.comparingLong((String k) ->
                                byProduct.stream().filter(m -> m.containsKey(k)).count())
                        .reversed()));
        for (String key : keys)
            addRow(
                    rows,
                    SpecGroups.name(SpecGroups.of(key)),
                    labels.get(key),
                    byProduct.stream().map(m -> m.get(key)).toList());
    }

    /** Thêm dòng khi có ít nhất một giá trị; đánh dấu khác nhau khi giá trị khác (bỏ qua khoảng trắng, hoa thường). */
    private static void addRow(List<Comparison.Row> rows, String group, String name, List<String> values) {
        if (values.stream().allMatch(Objects::isNull)) return;
        long distinct = values.stream()
                .map(v -> v == null ? "" : SpecGroups.key(v).replace(" ", ""))
                .distinct()
                .count();
        rows.add(new Comparison.Row(group, name, values, distinct > 1));
    }
}
