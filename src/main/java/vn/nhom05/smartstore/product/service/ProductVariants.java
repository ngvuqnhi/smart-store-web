package vn.nhom05.smartstore.product.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import vn.nhom05.smartstore.product.dto.Offer;
import vn.nhom05.smartstore.product.dto.ProductVariant;
import vn.nhom05.smartstore.product.repository.CatalogRepository;
import vn.nhom05.smartstore.product.service.CatalogIndex.Entry;
import vn.nhom05.smartstore.product.service.CatalogIndex.Snapshot;

/**
 * Các phiên bản cùng dòng máy để chọn trên trang chi tiết: khác cấu hình, cỡ màn hình, kết nối, màu (cùng họ sản phẩm)
 * hoặc khác SKU của cùng một mẫu.
 */
@Component
class ProductVariants {
    private static final Comparator<ProductConfig> ORDER = Comparator.comparing(
                    ProductConfig::screenInch, Comparator.nullsFirst(Comparator.<Double>naturalOrder()))
            .thenComparing(c -> c.network() == null ? "" : c.network().equals(ProductConfig.WIFI) ? " " : c.network())
            .thenComparing(ProductConfig::caseMm, Comparator.nullsFirst(Comparator.<Integer>naturalOrder()))
            .thenComparing(ProductConfig::ramGb, Comparator.nullsFirst(Comparator.<Integer>naturalOrder()))
            .thenComparing(ProductConfig::storageGb, Comparator.nullsFirst(Comparator.<Integer>naturalOrder()))
            .thenComparing(ProductConfig::color, Comparator.nullsFirst(Comparator.<String>naturalOrder()));

    private final CatalogRepository catalog;
    private final CatalogIndex index;

    ProductVariants(CatalogRepository catalog, CatalogIndex index) {
        this.catalog = catalog;
        this.index = index;
    }

    List<ProductVariant> of(long productKey) {
        Snapshot s = index.get();
        List<Long> family = s.sameFamily(productKey);
        if (family.size() < 2) return skuVariants(productKey, s.skuFamilies().getOrDefault(productKey, List.of()));
        var variantKey = ProductFamilies.variantKey(
                family.stream().map(k -> s.byKey().get(k).config()).toList());
        Map<ProductConfig, Set<Long>> own = new LinkedHashMap<>();
        Map<String, String> colors = new HashMap<>();
        for (Long key : family) {
            Entry entry = s.byKey().get(key);
            own.computeIfAbsent(variantKey.apply(entry.config()), c -> new LinkedHashSet<>())
                    .add(key);
            String color = entry.config().color();
            if (color != null) colors.putIfAbsent(color, ProductConfig.colorLabel(entry.name(), color));
        }
        // Mỗi lựa chọn gồm các sản phẩm của nó và các tin cùng model ở nhà bán khác. Các màu của một nhà bán có thể đã
        // gom chung một model (để so giá với nhà bán không ghi màu): mỗi màu vẫn là một lựa chọn, không tính màu khác.
        Set<Long> members = new HashSet<>(family);
        Set<Long> current = new HashSet<>(s.sameModel(productKey));
        Map<ProductConfig, Set<Long>> variants = new LinkedHashMap<>();
        own.forEach((config, keys) -> {
            Set<Long> all = new LinkedHashSet<>(keys);
            for (Long key : keys)
                for (Long other : s.sameModel(key)) if (!members.contains(other)) all.add(other);
            variants.put(config, all);
        });
        Map<String, List<Offer>> offers = activeOffers(
                variants.values().stream().flatMap(Set::stream).distinct().toList());
        // Sản phẩm ở nhà bán khác (không thuộc họ) chọn lựa chọn cùng model với nó; tin không ghi màu khớp mọi màu thì
        // không đánh dấu lựa chọn nào thay vì đánh dấu tất cả.
        Set<ProductConfig> matching = own.entrySet().stream()
                .filter(v -> members.contains(productKey)
                        ? v.getValue().contains(productKey)
                        : v.getValue().stream().anyMatch(current::contains))
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
        return variants.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(ORDER))
                .map(v -> variant(
                        v.getValue(),
                        own.get(v.getKey()),
                        offers,
                        productKey,
                        matching.size() == 1 && matching.contains(v.getKey()),
                        label(v.getKey(), colors)))
                .toList();
    }

    private List<ProductVariant> skuVariants(long productKey, List<ProductFamilies.Version> versions) {
        if (versions.size() < 2) return List.of();
        Map<String, List<Offer>> offers = activeOffers(
                versions.stream().flatMap(v -> v.keys().stream()).distinct().toList());
        List<String> labels = skuLabels(versions);
        List<ProductVariant> variants = new ArrayList<>();
        for (int i = 0; i < versions.size(); i++) {
            var version = versions.get(i);
            variants.add(
                    variant(
                            version.keys(),
                            version.keys(),
                            offers,
                            productKey,
                            version.keys().contains(productKey),
                            labels.get(i)));
        }
        return variants;
    }

    /**
     * Một lựa chọn: giá tốt nhất trong các sản phẩm của nó; lựa chọn đang xem dẫn về đúng sản phẩm đang xem, lựa chọn
     * khác dẫn về sản phẩm của chính lựa chọn đó ({@code targets}, như đúng màu) nếu có chào bán.
     */
    private static ProductVariant variant(
            Collection<Long> keys,
            Collection<Long> targets,
            Map<String, List<Offer>> offers,
            long productKey,
            boolean selected,
            String label) {
        List<Offer> all = keys.stream()
                .flatMap(k -> offers.getOrDefault(k.toString(), List.of()).stream())
                .toList();
        Offer best = all.stream()
                .min(Offer.BEST)
                .orElse(Offer.none(keys.iterator().next().toString()));
        String link = selected
                ? Long.toString(productKey)
                : targets.stream()
                        .flatMap(k -> offers.getOrDefault(k.toString(), List.of()).stream())
                        .min(Offer.BEST)
                        .map(Offer::productId)
                        .orElse(best.productId());
        return new ProductVariant(
                link,
                label,
                (int) all.stream().map(Offer::supplierId).distinct().count(),
                best,
                selected);
    }

    private Map<String, List<Offer>> activeOffers(List<Long> keys) {
        Snapshot s = index.get();
        return catalog.offersOfProducts(keys).stream()
                .filter(Offer::active)
                .filter(s::current)
                .collect(Collectors.groupingBy(Offer::productId));
    }

    private static String label(ProductConfig c, Map<String, String> colors) {
        List<String> parts = new ArrayList<>();
        if (c.screenInch() != null) parts.add(ProductConfig.inches(c.screenInch()) + " inch");
        if (c.network() != null) parts.add(c.network());
        if (c.caseMm() != null) parts.add(c.caseMm() + " mm");
        String configuration = c.label();
        if (!configuration.isEmpty()) parts.add(configuration);
        if (c.color() != null) parts.add(colors.getOrDefault(c.color(), c.color()));
        return String.join(" · ", parts);
    }

    /** Nhãn chỉ ghi CPU, GPU, dung lượng khác nhau giữa các SKU; SKU trùng cấu hình (khác màu, HĐH) ghi thêm mã. */
    private static List<String> skuLabels(List<ProductFamilies.Version> versions) {
        boolean cpu = differsWhereStated(versions, v -> v.config().cpu());
        boolean gpu = differsWhereStated(versions, ProductFamilies.Version::gpu);
        boolean capacities = differs(versions, v -> v.config().ramGb())
                || differs(versions, v -> v.config().storageGb());
        List<String> labels = versions.stream()
                .map(v -> {
                    List<String> parts = new ArrayList<>();
                    if (cpu && v.config().cpu() != null)
                        parts.add(ProductConfig.cpuLabel(v.config().cpu()));
                    if (gpu && v.gpu() != null) parts.add(ProductFamilies.gpuLabel(v.gpu()));
                    if (capacities) parts.add(v.config().label());
                    return String.join(" · ", parts);
                })
                .toList();
        List<String> result = new ArrayList<>();
        for (int i = 0; i < versions.size(); i++) {
            String label = labels.get(i);
            String code = versions.get(i).code().toUpperCase(Locale.ROOT);
            result.add(
                    label.isEmpty()
                            ? "Mã " + code
                            : Collections.frequency(labels, label) > 1 ? label + " · " + code : label);
        }
        return result;
    }

    private static <T> boolean differsWhereStated(List<T> items, Function<T, Object> value) {
        return items.stream().map(value).filter(Objects::nonNull).distinct().count() > 1;
    }

    private static <T> boolean differs(List<T> items, Function<T, Object> value) {
        return items.stream().map(value).allMatch(Objects::nonNull)
                && items.stream().map(value).distinct().count() > 1;
    }
}
