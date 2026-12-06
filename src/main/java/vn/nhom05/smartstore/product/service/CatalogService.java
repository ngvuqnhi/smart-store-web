package vn.nhom05.smartstore.product.service;

import java.math.BigDecimal;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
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
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.common.CatalogLabels;
import vn.nhom05.smartstore.common.Formats;
import vn.nhom05.smartstore.product.dto.Brand;
import vn.nhom05.smartstore.product.dto.CatalogFacets;
import vn.nhom05.smartstore.product.dto.CatalogFilter;
import vn.nhom05.smartstore.product.dto.Category;
import vn.nhom05.smartstore.product.dto.Comparison;
import vn.nhom05.smartstore.product.dto.ComparisonRow;
import vn.nhom05.smartstore.product.dto.Offer;
import vn.nhom05.smartstore.product.dto.PageResult;
import vn.nhom05.smartstore.product.dto.PricePoint;
import vn.nhom05.smartstore.product.dto.Product;
import vn.nhom05.smartstore.product.dto.ProductCard;
import vn.nhom05.smartstore.product.dto.ProductVariant;
import vn.nhom05.smartstore.product.dto.Spec;
import vn.nhom05.smartstore.product.dto.SpecSection;
import vn.nhom05.smartstore.product.dto.Supplier;
import vn.nhom05.smartstore.product.dto.SupplierOffer;
import vn.nhom05.smartstore.product.dto.Warranty;
import vn.nhom05.smartstore.product.repository.CatalogRepository;
import vn.nhom05.smartstore.product.repository.CatalogRepository.ProductRow;
import vn.nhom05.smartstore.product.repository.CatalogRepository.SpecRow;
import vn.nhom05.smartstore.product.service.CatalogIndex.Entry;
import vn.nhom05.smartstore.product.service.CatalogIndex.Snapshot;

@Service
public class CatalogService {
    private static final Set<String> SORTS = Set.of("featured", "price-asc", "price-desc");
    private static final int MAX_PAGE_SIZE = 100;

    private static final int RECOMMEND_BATCH = 50;

    private static final Comparator<Entry> FEATURED = Comparator.comparingInt(Entry::retailerCount)
            .reversed()
            .thenComparing(Entry::inStock, Comparator.reverseOrder())
            .thenComparing(e -> e.imageUrl() != null, Comparator.reverseOrder())
            .thenComparing(Entry::observedAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparingLong(Entry::key);

    private final CatalogRepository catalog;
    private final CatalogIndex index;

    public CatalogService(CatalogRepository catalog, CatalogIndex index) {
        this.catalog = catalog;
        this.index = index;
    }

    public List<Category> categories() {
        Snapshot s = index.get();
        Set<String> withProducts = s.entries().stream()
                .map(Entry::categoryKey)
                .filter(Objects::nonNull)
                .map(s.categoryByKey()::get)
                .filter(Objects::nonNull)
                .map(Category::id)
                .collect(Collectors.toSet());
        List<Category> list = new ArrayList<>(s.categoryByKey().values().stream()
                .distinct()
                .filter(c -> c.productCount() > 0 && (c.parentId() != null || withProducts.contains(c.id())))
                .sorted(Comparator.comparingLong(Category::productCount)
                        .reversed()
                        .thenComparing(Category::name))
                .toList());
        long uncategorized = onePerModel(s.entries().stream()
                        .filter(e -> e.categoryKey() == null)
                        .toList())
                .size();
        if (uncategorized > 0)
            list.add(new Category(
                    CatalogLabels.UNCATEGORIZED_ID,
                    null,
                    CatalogLabels.UNCATEGORIZED_NAME,
                    "store",
                    null,
                    uncategorized));
        return list;
    }

    public List<Category> topCategories(int limit) {
        return categories().stream()
                .filter(c -> !c.id().equals(CatalogLabels.UNCATEGORIZED_ID))
                .limit(limit)
                .toList();
    }

    Category topCategory(Category category) {
        Map<Long, Category> byKey = index.get().categoryByKey();
        Category current = category;
        for (int depth = 0; current != null && current.parentId() != null && depth < 10; depth++) {
            Long parent = CatalogRepository.key(current.parentId());
            Category next = parent == null ? null : byKey.get(parent);
            if (next == null || next.id().equals(current.id())) break;
            current = next;
        }
        return current;
    }

    public Optional<Category> categoryByCode(String code) {
        return code == null
                ? Optional.empty()
                : Optional.ofNullable(index.get().categoryByCode().get(code));
    }

    public List<Brand> brands() {
        Map<String, Long> counts = new HashMap<>();
        Map<String, Map<String, Integer>> spellings = new HashMap<>();
        for (Entry e : onePerModel(index.get().entries())) {
            String code = brandCode(e.brand());
            if (code.isEmpty()) continue;
            counts.merge(code, 1L, Long::sum);
            spellings
                    .computeIfAbsent(code, k -> new HashMap<>())
                    .merge(e.brand().trim(), 1, Integer::sum);
        }
        return counts.entrySet().stream()
                .map(c -> new Brand(
                        c.getKey(),
                        spellings.get(c.getKey()).entrySet().stream()
                                .max(Map.Entry.<String, Integer>comparingByValue()
                                        .thenComparing(Map.Entry.comparingByKey(Comparator.reverseOrder())))
                                .orElseThrow()
                                .getKey(),
                        c.getValue()))
                .sorted(Comparator.comparingLong(Brand::productCount).reversed().thenComparing(Brand::code))
                .toList();
    }

    public static String brandCode(String brand) {
        if (brand == null) return "";
        return Formats.normalize(brand.trim()).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
    }

    public String categoryName(String id) {
        if (id == null) return null;
        if (id.equals(CatalogLabels.UNCATEGORIZED_ID)) return CatalogLabels.UNCATEGORIZED_NAME;
        Long key = CatalogRepository.key(id);
        Category category = key == null ? null : index.get().categoryByKey().get(key);
        return category == null ? null : category.name();
    }

    public List<Supplier> suppliers() {
        return index.get().suppliers();
    }

    public Supplier supplier(String id) {
        return suppliers().stream().filter(s -> s.id().equals(id)).findFirst().orElseThrow(ApiException::missing);
    }

    public PageResult<SupplierOffer> supplierOffers(String id, int page, int size) {
        checkPage(page, size);
        long key = CatalogRepository.key(supplier(id).id());
        List<Entry> matches = index.get().entries().stream()
                .filter(e -> e.soldBy(key))
                .sorted(FEATURED)
                .toList();
        List<Entry> shown = slice(matches, page, size);
        Map<String, Offer> offers = catalog
                .retailerOffers(key, shown.stream().map(Entry::key).toList())
                .stream()
                .collect(Collectors.toMap(Offer::productId, Function.identity(), (best, other) -> best));
        List<SupplierOffer> rows = shown.stream()
                .filter(e -> offers.containsKey(e.id()))
                .map(e -> new SupplierOffer(offers.get(e.id()), e.name(), firstImage(e)))
                .toList();
        return new PageResult<>(rows, page, size, matches.size());
    }

    private String firstImage(Entry e) {
        return ProductContent.images(index.get().imageOfModel(e.key()), List.of()).stream()
                .findFirst()
                .map(ProductContent::thumbnail)
                .orElse(null);
    }

    public PageResult<ProductCard> page(
            String query, String category, String sort, boolean inStock, int page, int size) {
        return page(query, category, sort, inStock, page, size, CatalogFilter.ALL);
    }

    public PageResult<ProductCard> page(
            String query, String category, String sort, boolean inStock, int page, int size, CatalogFilter filters) {
        checkPage(page, size);
        if (query.length() > 200) throw ApiException.invalid("Từ khóa tối đa 200 ký tự.");
        if (!SORTS.contains(sort)) throw ApiException.invalid("Kiểu sắp xếp không hợp lệ.");
        List<Entry> candidates = matching(query, category, e -> matchesConfig(e, filters));
        if (!filters.supplier().isEmpty()) {
            Long retailer = CatalogRepository.key(filters.supplier());
            if (retailer == null || suppliers().stream().noneMatch(s -> s.id().equals(retailer.toString())))
                throw ApiException.invalid("Nhà bán không hợp lệ.");
            List<Long> keys = candidates.stream()
                    .filter(e -> e.soldBy(retailer))
                    .map(Entry::key)
                    .toList();
            Map<String, Offer> offers = new HashMap<>();
            // Chia nhỏ danh sách tham số SQL khi catalog lớn.
            for (int start = 0; start < keys.size(); start += 500)
                for (Offer offer :
                        catalog.retailerOffers(retailer, keys.subList(start, Math.min(start + 500, keys.size()))))
                    if ((!inStock || offer.available()) && filters.acceptsPrice(offer.price()))
                        offers.putIfAbsent(offer.productId(), offer);
            Comparator<Entry> order = FEATURED;
            if (!sort.equals("featured")) {
                Comparator<BigDecimal> prices =
                        sort.equals("price-asc") ? Comparator.naturalOrder() : Comparator.reverseOrder();
                order = Comparator.comparing((Entry e) -> offers.get(e.id()).price(), Comparator.nullsLast(prices))
                        .thenComparing(FEATURED);
            }
            List<Entry> matches = onePerModel(candidates.stream()
                    .filter(e -> offers.containsKey(e.id()))
                    .sorted(order)
                    .toList());
            return new PageResult<>(cards(slice(matches, page, size), offers), page, size, matches.size());
        }
        List<Entry> matches = onePerModel(candidates.stream()
                .filter(e -> (!inStock || e.inStock()) && filters.acceptsPrice(e.shownPrice()))
                .sorted(order(sort))
                .toList());
        return new PageResult<>(cards(slice(matches, page, size)), page, size, matches.size());
    }

    private static boolean matchesConfig(Entry e, CatalogFilter f) {
        return (f.brand().isEmpty() || brandCode(e.brand()).equals(brandCode(f.brand())))
                && (f.ram() == null || f.ram().equals(e.config().ramGb()))
                && (f.storage() == null || f.storage().equals(e.config().storageGb()))
                && (f.cpu().isEmpty() || f.cpu().equals(e.config().cpu()))
                && (f.gpu().isEmpty() || f.gpu().equals(ProductFamilies.gpu(e.name())));
    }

    public CatalogFacets facets(String query, String category) {
        List<Entry> entries = matching(query, category, e -> true);
        Set<String> brands = entries.stream().map(e -> brandCode(e.brand())).collect(Collectors.toSet());
        Set<Long> retailers = entries.stream()
                .flatMapToLong(e -> Arrays.stream(e.retailerKeys()))
                .boxed()
                .collect(Collectors.toSet());
        return new CatalogFacets(
                brands().stream().filter(b -> brands.contains(b.code())).toList(),
                entries.stream()
                        .map(e -> e.config().ramGb())
                        .filter(Objects::nonNull)
                        .distinct()
                        .sorted()
                        .toList(),
                entries.stream()
                        .map(e -> e.config().storageGb())
                        .filter(Objects::nonNull)
                        .distinct()
                        .sorted()
                        .toList(),
                entries.stream()
                        .map(e -> e.config().cpu())
                        .filter(Objects::nonNull)
                        .distinct()
                        .sorted()
                        .toList(),
                entries.stream()
                        .map(e -> ProductFamilies.gpu(e.name()))
                        .filter(Objects::nonNull)
                        .distinct()
                        .sorted()
                        .toList(),
                suppliers().stream()
                        .filter(s -> retailers.contains(Long.parseLong(s.id())))
                        .toList());
    }

    public List<ProductCard> featured(int limit) {
        return cards(onePerModel(index.get().entries().stream().sorted(FEATURED).toList()).stream()
                .limit(limit)
                .toList());
    }

    private static List<Entry> onePerModel(List<Entry> sorted) {
        Set<Long> seen = new HashSet<>();
        return sorted.stream()
                .filter(e -> e.groupKey() == null || seen.add(e.groupKey()))
                .toList();
    }

    public List<ProductCard> related(Product product, int limit) {
        if (CatalogRepository.key(product.categoryId()) == null) return List.of();
        Snapshot s = index.get();
        Set<Long> sameModel = new HashSet<>(s.sameModel(Long.parseLong(product.id())));
        Offer own = product.ownOffer();
        double price = own == null || own.price() == null ? 0 : own.price().doubleValue();
        Comparator<Entry> order = Comparator.comparing(Entry::inStock, Comparator.reverseOrder())
                .thenComparingDouble(e ->
                        price <= 0 || e.shownPrice() == null || e.shownPrice().signum() <= 0
                                ? Double.MAX_VALUE
                                : Math.abs(Math.log(e.shownPrice().doubleValue() / price)))
                .thenComparing(FEATURED);
        return cards(onePerModel(s.entries().stream()
                        .filter(e -> e.categoryKey() != null && !sameModel.contains(e.key()))
                        .filter(e -> {
                            Category category = s.categoryByKey().get(e.categoryKey());
                            return category != null && category.id().equals(product.categoryId());
                        })
                        .sorted(order)
                        .toList())
                .stream()
                .limit(limit)
                .toList());
    }

    public PageResult<ComparisonRow> comparison(String category, int page, int size) {
        checkPage(page, size);
        Snapshot s = index.get();
        List<Entry> matches = onePerModel(matching("", category, e -> e.retailerCount() >= 2).stream()
                .sorted(FEATURED)
                .toList());
        List<Entry> shown = slice(matches, page, size);
        Map<Long, Long> rowOf = new HashMap<>();
        for (Entry e : shown) for (Long member : s.sameModel(e.key())) rowOf.put(member, e.key());
        Map<Long, List<Offer>> offers = catalog.offersOfProducts(rowOf.keySet()).stream()
                .filter(Offer::active)
                .collect(Collectors.groupingBy(o -> rowOf.get(Long.valueOf(o.productId()))));
        List<ComparisonRow> rows = cards(shown).stream()
                .map(card -> new ComparisonRow(
                        card, onePerRetailer(offers.getOrDefault(Long.valueOf(card.id()), List.of()), null)))
                .toList();
        return new PageResult<>(rows, page, size, matches.size());
    }

    private List<Entry> matching(String query, String category, Predicate<Entry> extra) {
        Snapshot s = index.get();
        String[] words = Arrays.stream(Formats.normalize(query).trim().split("\\s+"))
                .filter(w -> !w.isEmpty())
                .toArray(String[]::new);
        Predicate<Entry> inCategory = categoryFilter(s, category);
        return s.entries().stream()
                .filter(inCategory)
                .filter(extra)
                .filter(e -> Arrays.stream(words).allMatch(e.searchText()::contains))
                .toList();
    }

    private static Predicate<Entry> categoryFilter(Snapshot s, String category) {
        if (category == null || category.isBlank()) return e -> true;
        if (category.equals(CatalogLabels.UNCATEGORIZED_ID)) return e -> e.categoryKey() == null;
        Long key = CatalogRepository.key(category);
        if (key == null) return e -> false;
        Set<Long> keys = s.coveredKeys(key);
        return e -> e.categoryKey() != null && keys.contains(e.categoryKey());
    }

    private static Comparator<Entry> order(String sort) {
        return switch (sort) {
            case "price-asc" -> Comparator.comparing(Entry::shownPrice, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(FEATURED);
            case "price-desc" -> Comparator.comparing(
                            Entry::shownPrice, Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(FEATURED);
            default -> FEATURED;
        };
    }

    private static <T> List<T> slice(List<T> all, int page, int size) {
        int start = (int) Math.min((long) page * size, all.size());
        return all.subList(start, Math.min(start + size, all.size()));
    }

    private static void checkPage(int page, int size) {
        if (page < 0 || page > 100_000 || size < 1 || size > MAX_PAGE_SIZE)
            throw ApiException.invalid("Phân trang không hợp lệ.");
    }

    private List<ProductCard> cards(List<Entry> entries) {
        return cards(entries, null);
    }

    private List<ProductCard> cards(List<Entry> entries, Map<String, Offer> selectedOffers) {
        if (entries.isEmpty()) return List.of();
        Snapshot s = index.get();
        Set<Long> keys = new HashSet<>();
        for (Entry e : entries) keys.addAll(s.sameModel(e.key()));
        Map<String, Offer> bestOfProduct = selectedOffers != null
                ? selectedOffers
                : catalog.bestOffers(keys).stream()
                        .collect(Collectors.toMap(Offer::productId, Function.identity(), (a, b) -> a));
        return entries.stream()
                .map(e -> {
                    Category category =
                            e.categoryKey() == null ? null : s.categoryByKey().get(e.categoryKey());
                    Category top = topCategory(category);
                    return new ProductCard(
                            e.id(),
                            e.name(),
                            e.brand(),
                            category == null ? CatalogLabels.UNCATEGORIZED_ID : category.id(),
                            category == null ? CatalogLabels.UNCATEGORIZED_NAME : category.name(),
                            category == null ? "store" : category.icon(),
                            firstImage(e),
                            e.retailerCount(),
                            selectedOffers != null
                                    ? selectedOffers.get(e.id())
                                    : s.sameModel(e.key()).stream()
                                            .map(member -> bestOfProduct.get(Long.toString(member)))
                                            .filter(Objects::nonNull)
                                            .min(Offer.BEST)
                                            .orElse(Offer.none(e.id())),
                            configurationLabel(s.modelConfig(e.key())),
                            s.variantCount(e.key()),
                            top == null ? CatalogLabels.UNCATEGORIZED_ID : top.id(),
                            top == null ? CatalogLabels.UNCATEGORIZED_NAME : top.name());
                })
                .toList();
    }

    public Optional<Product> find(String id) {
        Long key = CatalogRepository.key(id);
        if (key == null) return Optional.empty();
        return catalog.product(key).map(row -> {
            Category category = row.categoryKey() == null
                    ? null
                    : index.get().categoryByKey().get(row.categoryKey());
            String viewed = Long.toString(row.key());
            List<Offer> offers = onePerRetailer(
                    catalog.offersOfProducts(index.get().sameModel(row.key())).stream()
                            .filter(Offer::active)
                            .toList(),
                    viewed);
            List<SpecRow> specRows = catalog.specs(row.key());
            List<Spec> specs = ProductContent.specs(specRows);
            String specsFrom = null;
            for (Offer other : offers) {
                if (!specs.isEmpty() || other.productId().equals(viewed)) continue;
                Long otherKey = CatalogRepository.key(other.productId());
                List<Spec> borrowed = otherKey == null ? List.of() : ProductContent.specs(catalog.specs(otherKey));
                if (borrowed.isEmpty()) continue;
                specs = borrowed;
                specsFrom = other.supplierName();
            }
            String description = ProductContent.descriptionHtml(row.description(), row.name());
            if (description == null)
                description = ProductContent.descriptionHtml(ProductContent.descriptionFromSpecs(specRows), row.name());
            Category top = topCategory(category);
            return new Product(
                    Long.toString(row.key()),
                    row.name(),
                    row.brand(),
                    category == null ? CatalogLabels.UNCATEGORIZED_ID : category.id(),
                    category == null ? CatalogLabels.UNCATEGORIZED_NAME : category.name(),
                    category == null ? "store" : category.icon(),
                    description,
                    images(row),
                    specs,
                    specsFrom,
                    offers,
                    variants(row.key()),
                    top == null ? CatalogLabels.UNCATEGORIZED_ID : top.id(),
                    top == null ? CatalogLabels.UNCATEGORIZED_NAME : top.name());
        });
    }

    public List<ProductVariant> variants(long productKey) {
        Snapshot s = index.get();
        List<Long> family = s.sameFamily(productKey);
        if (family.size() < 2) return skuVariants(productKey, s.skuFamilies().getOrDefault(productKey, List.of()));
        Set<Long> current = new HashSet<>(s.sameModel(productKey));
        var variantKey = ProductFamilies.variantKey(
                family.stream().map(k -> s.byKey().get(k).config()).toList());
        Map<ProductConfig, Set<Long>> variants = new LinkedHashMap<>();
        for (Long key : family)
            variants.computeIfAbsent(variantKey.apply(s.byKey().get(key).config()), c -> new LinkedHashSet<>())
                    .addAll(s.sameModel(key));
        Map<String, List<Offer>> offers =
                catalog
                        .offersOfProducts(variants.values().stream()
                                .flatMap(Set::stream)
                                .distinct()
                                .toList())
                        .stream()
                        .filter(Offer::active)
                        .collect(Collectors.groupingBy(Offer::productId));
        return variants.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(VARIANT_ORDER))
                .map(v -> {
                    List<Offer> all = v.getValue().stream()
                            .flatMap(k -> offers.getOrDefault(k.toString(), List.of()).stream())
                            .toList();
                    Offer best = all.stream()
                            .min(Offer.BEST)
                            .orElse(Offer.none(v.getValue().iterator().next().toString()));
                    boolean selected = v.getValue().stream().anyMatch(current::contains);
                    String destination = selected ? Long.toString(productKey) : best.productId();
                    return new ProductVariant(
                            destination,
                            variantLabel(v.getKey()),
                            (int) all.stream().map(Offer::supplierId).distinct().count(),
                            best,
                            selected);
                })
                .toList();
    }

    private List<ProductVariant> skuVariants(long productKey, List<ProductFamilies.Version> versions) {
        if (versions.size() < 2) return List.of();
        Map<String, List<Offer>> offers =
                catalog
                        .offersOfProducts(versions.stream()
                                .flatMap(v -> v.keys().stream())
                                .distinct()
                                .toList())
                        .stream()
                        .filter(Offer::active)
                        .collect(Collectors.groupingBy(Offer::productId));
        List<String> labels = skuLabels(versions);
        List<ProductVariant> variants = new ArrayList<>();
        for (int i = 0; i < versions.size(); i++) {
            var version = versions.get(i);
            List<Offer> all = version.keys().stream()
                    .flatMap(k -> offers.getOrDefault(k.toString(), List.of()).stream())
                    .toList();
            Offer best = all.stream()
                    .min(Offer.BEST)
                    .orElse(Offer.none(version.keys().getFirst().toString()));
            boolean selected = version.keys().contains(productKey);
            variants.add(new ProductVariant(
                    selected ? Long.toString(productKey) : best.productId(),
                    labels.get(i),
                    (int) all.stream().map(Offer::supplierId).distinct().count(),
                    best,
                    selected));
        }
        return variants;
    }

    /** Nhãn chỉ ghi CPU, GPU, dung lượng khác nhau giữa các SKU; SKU trùng cấu hình (khác màu, hệ điều hành) ghi thêm mã. */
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
                    if (capacities) parts.add(configurationLabel(v.config()));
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

    private static final Comparator<ProductConfig> VARIANT_ORDER = Comparator.comparing(
                    ProductConfig::screenInch, Comparator.nullsFirst(Comparator.<Double>naturalOrder()))
            .thenComparing(c -> c.network() == null ? "" : c.network().equals(ProductConfig.WIFI) ? " " : c.network())
            .thenComparing(ProductConfig::ramGb, Comparator.nullsFirst(Comparator.<Integer>naturalOrder()))
            .thenComparing(ProductConfig::storageGb, Comparator.nullsFirst(Comparator.<Integer>naturalOrder()));

    private static String variantLabel(ProductConfig c) {
        List<String> parts = new ArrayList<>();
        if (c.screenInch() != null) parts.add(ProductConfig.inches(c.screenInch()) + " inch");
        if (c.network() != null) parts.add(c.network());
        String configuration = configurationLabel(c);
        if (!configuration.isEmpty()) parts.add(configuration);
        return String.join(" · ", parts);
    }

    private static String configurationLabel(ProductConfig c) {
        List<String> parts = new ArrayList<>();
        if (c.ramGb() != null) parts.add("RAM " + c.ramGb() + " GB");
        if (c.storageGb() != null) parts.add("Lưu trữ " + capacity(c.storageGb()));
        return String.join(" · ", parts);
    }

    private static String capacity(int gb) {
        return gb >= 1024 && gb % 1024 == 0 ? (gb / 1024) + " TB" : gb + " GB";
    }

    public Product product(String id) {
        return find(id).orElseThrow(ApiException::missing);
    }

    private List<String> images(ProductRow row) {
        Snapshot s = index.get();
        List<String> own = ProductContent.images(row.imageUrl(), catalog.listingImages(row.key())).stream()
                .filter(url -> !s.siteImages().contains(url))
                .toList();
        return own.isEmpty() ? ProductContent.images(s.imageOfModel(row.key()), List.of()) : own;
    }

    private static List<Offer> onePerRetailer(List<Offer> offers, String ownProductId) {
        Map<String, Offer> chosen = new LinkedHashMap<>();
        for (Offer offer : offers)
            chosen.merge(Objects.toString(offer.supplierId(), offer.supplierName()), offer, (a, b) -> {
                if (a.productId().equals(ownProductId)) return a;
                if (b.productId().equals(ownProductId)) return b;
                return Offer.BEST.compare(a, b) <= 0 ? a : b;
            });
        return chosen.values().stream().sorted(Offer.CHEAPEST).toList();
    }

    public String productName(String id) {
        Long key = CatalogRepository.key(id);
        Entry entry = key == null ? null : index.get().byKey().get(key);
        return entry == null ? null : entry.name();
    }

    public boolean productExists(String id) {
        Long key = CatalogRepository.key(id);
        return key != null && index.get().byKey().containsKey(key);
    }

    public String canonicalProductId(String id) {
        Long key = CatalogRepository.key(id);
        if (key == null) throw ApiException.missing();
        return Long.toString(key);
    }

    public Map<String, ProductCard> cardsOf(Collection<String> ids) {
        Snapshot s = index.get();
        List<Entry> entries = ids.stream()
                .map(CatalogRepository::key)
                .filter(Objects::nonNull)
                .map(s.byKey()::get)
                .filter(Objects::nonNull)
                .toList();
        return cards(entries).stream()
                .collect(Collectors.toMap(ProductCard::id, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    }

    public static final int MAX_COMPARE = 3;

    public Comparison compare(List<String> ids) {
        List<String> unique = ids.stream()
                .map(String::trim)
                .filter(id -> !id.isEmpty())
                .map(id -> CatalogRepository.key(id) == null ? id : canonicalProductId(id))
                .distinct()
                .toList();
        Snapshot s = index.get();
        List<Product> products = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (String id : unique.subList(0, Math.min(MAX_COMPARE, unique.size())))
            find(id).ifPresentOrElse(products::add, () -> missing.add(id));
        List<Comparison.Column> columns = products.stream()
                .map(p -> new Comparison.Column(
                        p.id(),
                        p.name(),
                        p.brand(),
                        p.categoryName(),
                        p.topCategoryId(),
                        p.topCategoryName(),
                        p.icon(),
                        p.images().isEmpty() ? null : p.images().getFirst(),
                        p.offers().size(),
                        p.bestOffer(),
                        p.specsFrom()))
                .toList();
        List<Comparison.Row> rows = new ArrayList<>();
        List<ProductConfig> configs = products.stream()
                .map(p -> {
                    Long key = CatalogRepository.key(p.id());
                    Entry entry = key == null ? null : s.byKey().get(key);
                    return entry == null ? ProductConfig.UNKNOWN : entry.config();
                })
                .toList();
        String main = "Cấu hình chính";
        addRow(
                rows,
                main,
                "RAM",
                configs.stream().map(c -> gigabytes(c.ramGb())).toList());
        addRow(
                rows,
                main,
                "Ổ cứng / bộ nhớ trong",
                configs.stream().map(c -> gigabytes(c.storageGb())).toList());
        Map<String, String> labels = new LinkedHashMap<>();
        List<Map<String, String>> byProduct = new ArrayList<>();
        for (Product p : products) {
            Map<String, String> values = new LinkedHashMap<>();
            for (Spec spec : p.specs()) {
                String key = specKey(spec.name());
                if (key.isEmpty() || spec.value() == null || spec.value().isBlank()) continue;
                labels.putIfAbsent(key, spec.name());
                values.putIfAbsent(key, spec.value());
            }
            byProduct.add(values);
        }
        List<String> keys = new ArrayList<>(labels.keySet());
        keys.sort(Comparator.comparingInt(CatalogService::specGroup)
                .thenComparing(Comparator.comparingLong((String k) ->
                                byProduct.stream().filter(m -> m.containsKey(k)).count())
                        .reversed()));
        for (String key : keys)
            addRow(
                    rows,
                    SPEC_GROUPS.get(specGroup(key)).name(),
                    labels.get(key),
                    byProduct.stream().map(m -> m.get(key)).toList());
        boolean mixed = columns.stream()
                        .map(Comparison.Column::topCategoryId)
                        .distinct()
                        .count()
                > 1;
        return new Comparison(columns, rows, missing, unique.size() > MAX_COMPARE, mixed);
    }

    public List<SpecSection> specSections(List<Spec> specs) {
        Map<Integer, List<Spec>> groups = new TreeMap<>();
        for (Spec spec : specs)
            groups.computeIfAbsent(specGroup(specKey(spec.name())), g -> new ArrayList<>())
                    .add(spec);
        return groups.entrySet().stream()
                .map(e -> new SpecSection(SPEC_GROUPS.get(e.getKey()).name(), e.getValue()))
                .toList();
    }

    public List<Warranty> warranties(Product product) {
        Map<String, Long> keys = new LinkedHashMap<>();
        for (Offer offer : product.offers()) {
            Long key = CatalogRepository.key(offer.productId());
            if (key != null) keys.put(offer.productId(), key);
        }
        Map<Long, Set<String>> text = new HashMap<>();
        for (CatalogRepository.SpecValue row : catalog.specValues(keys.values(), WARRANTY_SPECS))
            for (String line : ProductContent.lines(row.value()))
                text.computeIfAbsent(row.productKey(), k -> new LinkedHashSet<>())
                        .add(WARRANTY_TERM.matcher(line).matches() ? "Bảo hành " + line : line);
        return product.offers().stream()
                .sorted(Comparator.comparing((Offer o) -> !o.productId().equals(product.id())))
                .map(o -> new Warranty(
                        o.id(),
                        o.supplierName(),
                        o.productId(),
                        o.productId().equals(product.id()),
                        text.getOrDefault(keys.get(o.productId()), Set.of()).stream()
                                .limit(MAX_WARRANTY_LINES)
                                .toList()))
                .toList();
    }

    private static final List<String> WARRANTY_SPECS =
            List.of("warranty_information", "Bảo hành", "Bảo hành chi tiết", "Thời gian bảo hành");

    private static final Pattern WARRANTY_TERM = Pattern.compile("(?iu)\\d+\\s*(ngày|tháng|năm)\\b.*");

    private static final int MAX_WARRANTY_LINES = 6;

    private record SpecGroup(String name, List<String> keywords) {}

    private static final List<SpecGroup> SPEC_GROUPS = List.of(
            new SpecGroup("Đồ họa (GPU)", List.of("card", "vga", "gpu", "do hoa")),
            new SpecGroup(
                    "Bộ xử lý (CPU)", List.of("cpu", "chip", "chipset", "vi xu ly", "bo xu ly", "so nhan", "so luong")),
            new SpecGroup("RAM", List.of("ram", "bus")),
            new SpecGroup(
                    "Lưu trữ", List.of("o cung", "ssd", "hdd", "luu tru", "bo nho trong", "rom", "emmc", "the nho")),
            new SpecGroup(
                    "Màn hình",
                    List.of("man hinh", "do phan giai", "tan so quet", "tam nen", "cam ung", "do sang", "inch")),
            new SpecGroup("Pin và sạc", List.of("pin", "sac", "adapter", "nguon", "cong suat")),
            new SpecGroup(
                    "Kết nối và cổng",
                    List.of("cong", "ket noi", "wifi", "wi fi", "bluetooth", "usb", "hdmi", "lan", "jack", "khe")),
            new SpecGroup("Âm thanh và camera", List.of("am thanh", "loa", "micro", "camera", "webcam")),
            new SpecGroup(
                    "Thiết kế và trọng lượng",
                    List.of("trong luong", "khoi luong", "kich thuoc", "chat lieu", "mau", "thiet ke", "day")),
            new SpecGroup("Hệ điều hành", List.of("he dieu hanh", "windows", "phan mem")),
            new SpecGroup("Thông tin khác", List.of()));

    static int specGroup(String key) {
        String padded = " " + key + " ";
        for (int i = 0; i < SPEC_GROUPS.size() - 1; i++)
            for (String keyword : SPEC_GROUPS.get(i).keywords()) if (padded.contains(" " + keyword + " ")) return i;
        return SPEC_GROUPS.size() - 1;
    }

    private static void addRow(List<Comparison.Row> rows, String group, String name, List<String> values) {
        if (values.stream().allMatch(Objects::isNull)) return;
        long distinct = values.stream()
                .map(v -> v == null ? "" : specKey(v).replace(" ", ""))
                .distinct()
                .count();
        rows.add(new Comparison.Row(group, name, values, distinct > 1));
    }

    private static String gigabytes(Integer gb) {
        if (gb == null) return null;
        return gb >= 1024 && gb % 1024 == 0 ? gb / 1024 + " TB" : gb + " GB";
    }

    private static String specKey(String text) {
        return Formats.normalize(text).replaceAll("[^a-z0-9]+", " ").trim();
    }

    public List<String> knownProducts(List<String> ids) {
        Map<String, Long> keys = ids.stream()
                .filter(id -> CatalogRepository.key(id) != null)
                .collect(Collectors.toMap(id -> id, CatalogRepository::key, (a, b) -> a));
        Set<Long> known = catalog.knownProducts(new LinkedHashSet<>(keys.values()));
        return ids.stream()
                .filter(id -> keys.containsKey(id) && known.contains(keys.get(id)))
                .distinct()
                .toList();
    }

    public Offer offer(String id, boolean includeInactive) {
        Long key = CatalogRepository.key(id);
        if (key == null) throw ApiException.missing();
        return catalog.offer(key).filter(o -> includeInactive || o.active()).orElseThrow(ApiException::missing);
    }

    public Map<String, Offer> offers(Collection<String> ids) {
        List<Long> keys = ids.stream()
                .map(CatalogRepository::key)
                .filter(Objects::nonNull)
                .toList();
        return catalog.offers(keys).stream().collect(Collectors.toMap(Offer::id, Function.identity(), (a, b) -> a));
    }

    public List<PricePoint> history(String offerId) {
        offer(offerId, false);
        return catalog.priceHistory(CatalogRepository.key(offerId));
    }

    public URI sourceUrl(String offerId) {
        URI url;
        try {
            url = URI.create(offer(offerId, false).sourceUrl());
        } catch (IllegalArgumentException | NullPointerException e) {
            throw ApiException.invalid("Link nguồn không hợp lệ.");
        }
        if (!"https".equalsIgnoreCase(url.getScheme()) || url.getHost() == null || url.getUserInfo() != null)
            throw ApiException.invalid("Link nguồn không hợp lệ.");
        return url;
    }

    public List<Offer> recommendable(
            String categoryId, BigDecimal maxBudget, Map<String, String> preferences, int limit) {
        Snapshot s = index.get();
        Set<Long> categories = null;
        if (categoryId != null) {
            Long key = CatalogRepository.key(categoryId);
            if (key == null || !s.categoryByKey().containsKey(key))
                throw ApiException.invalid("Danh mục không tồn tại.");
            categories = s.coveredKeys(key);
        }
        List<SpecMatch> specs = new ArrayList<>();
        for (var preference : preferences.entrySet()) {
            if (!SpecMatch.SPEC_NAMES.containsKey(preference.getKey())) continue;
            SpecMatch match = SpecMatch.of(preference.getKey(), preference.getValue());
            if (match == null) throw ApiException.invalid("RAM và ổ cứng ghi theo dạng 16GB hoặc 1TB.");
            specs.add(match);
        }
        String brand = preferences.get("brand");
        Set<Long> inCategory = categories;
        List<Entry> candidates = s.entries().stream()
                .filter(e -> e.inStock() && e.buyablePrice() != null)
                .filter(e -> inCategory == null || (e.categoryKey() != null && inCategory.contains(e.categoryKey())))
                .filter(e -> maxBudget == null || e.buyablePrice().compareTo(maxBudget) <= 0)
                .filter(e -> brand == null || brand.equalsIgnoreCase(e.brand()))
                .filter(e -> specs.stream().allMatch(m -> m.matches(e.config())))
                .sorted(Comparator.comparing(Entry::buyablePrice).thenComparingLong(Entry::key))
                .toList();
        List<Offer> found = new ArrayList<>();
        for (int from = 0; from < candidates.size(); from += RECOMMEND_BATCH) {
            List<Entry> batch = candidates.subList(from, Math.min(from + RECOMMEND_BATCH, candidates.size()));
            found.addAll(catalog.buyableOffers(batch.stream().map(Entry::key).toList(), maxBudget));
            found.sort(Offer.CHEAPEST);
            int next = from + RECOMMEND_BATCH;
            if (found.size() >= limit
                    && (next >= candidates.size()
                            || candidates
                                            .get(next)
                                            .buyablePrice()
                                            .compareTo(found.get(limit - 1).price())
                                    > 0)) break;
        }
        return List.copyOf(found.subList(0, Math.min(limit, found.size())));
    }
}
