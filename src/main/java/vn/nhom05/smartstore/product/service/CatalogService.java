package vn.nhom05.smartstore.product.service;

import static vn.nhom05.smartstore.product.service.CatalogIndex.onePerModel;
import static vn.nhom05.smartstore.product.service.CatalogOrder.FEATURED;

import java.math.BigDecimal;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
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
import vn.nhom05.smartstore.product.dto.Spec;
import vn.nhom05.smartstore.product.dto.SpecSection;
import vn.nhom05.smartstore.product.dto.Supplier;
import vn.nhom05.smartstore.product.dto.SupplierOffer;
import vn.nhom05.smartstore.product.dto.Warranty;
import vn.nhom05.smartstore.product.repository.CatalogRepository;
import vn.nhom05.smartstore.product.service.CatalogIndex.Entry;
import vn.nhom05.smartstore.product.service.CatalogIndex.Snapshot;

/**
 * Cửa vào catalog cho controller và các chức năng khác. Danh sách, danh mục, hãng, nhà bán, thẻ sản phẩm và đề xuất xử
 * lý ở đây; tìm kiếm ({@link CatalogSearch}), bộ lọc ({@link CatalogFiltering}), chi tiết ({@link ProductDetails}) và so
 * sánh ({@link ProductComparison}) nằm ở lớp riêng.
 */
@Service
public class CatalogService {
    private static final int MAX_PAGE_SIZE = 100;
    private static final int RECOMMEND_BATCH = 50;
    /** Gợi ý theo bộ lọc ưu tiên sản phẩm giá từ 60% ngân sách trở lên. */
    static final BigDecimal BUDGET_FLOOR = new BigDecimal("0.6");
    /** Cách gọi khác của danh mục (theo code), đã bỏ dấu, viết thường. */
    private static final Map<String, List<String>> CATEGORY_ALIASES = Map.of(
            "laptops", List.of("may tinh xach tay", "notebook", "macbook"),
            "smartphones", List.of("smartphone", "iphone"),
            "tablets", List.of("ipad"),
            "desktop_pcs", List.of("may tinh de ban", "may bo", "case may tinh"),
            "monitors", List.of("man hinh may tinh"),
            "televisions", List.of("smart tv"),
            "printers", List.of("may photocopy"));
    /** Số mã sản phẩm tối đa trong một câu SQL. */
    private static final int SQL_BATCH = 500;

    private final CatalogRepository catalog;
    private final CatalogIndex index;
    private final CatalogSearch search;
    private final ProductDetails details;
    private final ProductComparison comparison;

    public CatalogService(
            CatalogRepository catalog,
            CatalogIndex index,
            CatalogSearch search,
            ProductDetails details,
            ProductComparison comparison) {
        this.catalog = catalog;
        this.index = index;
        this.search = search;
        this.details = details;
        this.comparison = comparison;
    }

    // ---- Danh mục, hãng, nhà bán ----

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

    public Optional<Category> categoryByCode(String code) {
        return code == null
                ? Optional.empty()
                : Optional.ofNullable(index.get().categoryByCode().get(code));
    }

    public String categoryName(String id) {
        if (id == null) return null;
        if (id.equals(CatalogLabels.UNCATEGORIZED_ID)) return CatalogLabels.UNCATEGORIZED_NAME;
        Long key = CatalogRepository.key(id);
        Category category = key == null ? null : index.get().categoryByKey().get(key);
        return category == null ? null : category.name();
    }

    /** Hãng theo số model; tên hiển thị là cách viết phổ biến nhất ("ASUS" thay vì "Asus "). */
    public List<Brand> brands() {
        Map<String, Long> counts = new HashMap<>();
        Map<String, Map<String, Integer>> spellings = new HashMap<>();
        for (Entry e : onePerModel(index.get().entries())) {
            String code = Brand.codeOf(e.brand());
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

    // ---- Danh sách sản phẩm, tìm kiếm, bộ lọc ----

    public PageResult<ProductCard> page(
            String query, String category, String sort, boolean inStock, int page, int size) {
        return page(query, category, sort, inStock, page, size, CatalogFilter.ALL);
    }

    /**
     * Một trang thẻ sản phẩm, mỗi model một thẻ. Có từ khóa và sắp "nổi bật" thì sản phẩm khớp sát hơn lên trước. Lọc
     * theo nhà bán thì giá, tình trạng và thứ tự theo chào bán của nhà bán đó.
     */
    public PageResult<ProductCard> page(
            String query, String category, String sort, boolean inStock, int page, int size, CatalogFilter filters) {
        checkPage(page, size);
        CatalogOrder.check(sort);
        CatalogSearch.Query q = search.query(query);
        List<Entry> candidates = search.find(q, category, e -> CatalogFiltering.matches(e, filters));
        Comparator<Entry> relevance = CatalogSearch.relevance(q, candidates, FEATURED);
        boolean byRelevance = relevance != null && sort.equals(CatalogOrder.FEATURED_SORT);
        if (!filters.supplier().isEmpty())
            return supplierPage(candidates, filters, sort, inStock, page, size, byRelevance ? relevance : null);
        List<Entry> matches = onePerModel(candidates.stream()
                .filter(e -> (!inStock || e.inStock()) && filters.acceptsPrice(e.shownPrice()))
                .sorted(byRelevance ? relevance : CatalogOrder.of(sort))
                .toList());
        return new PageResult<>(cards(slice(matches, page, size)), page, size, matches.size());
    }

    private PageResult<ProductCard> supplierPage(
            List<Entry> candidates,
            CatalogFilter filters,
            String sort,
            boolean inStock,
            int page,
            int size,
            Comparator<Entry> relevance) {
        Long retailer = CatalogRepository.key(filters.supplier());
        if (retailer == null || suppliers().stream().noneMatch(s -> s.id().equals(retailer.toString())))
            throw ApiException.invalid("Nhà bán không hợp lệ.");
        List<Long> keys = candidates.stream()
                .filter(e -> e.soldBy(retailer))
                .map(Entry::key)
                .toList();
        Map<String, Offer> offers = new HashMap<>();
        for (int start = 0; start < keys.size(); start += SQL_BATCH)
            for (Offer offer :
                    catalog.retailerOffers(retailer, keys.subList(start, Math.min(start + SQL_BATCH, keys.size()))))
                if ((!inStock || offer.available()) && filters.acceptsPrice(offer.price()))
                    offers.putIfAbsent(offer.productId(), offer);
        Comparator<Entry> order = relevance != null ? relevance : FEATURED;
        if (!sort.equals(CatalogOrder.FEATURED_SORT)) {
            Comparator<BigDecimal> prices =
                    sort.equals(CatalogOrder.PRICE_ASC) ? Comparator.naturalOrder() : Comparator.reverseOrder();
            order = Comparator.comparing((Entry e) -> offers.get(e.id()).price(), Comparator.nullsLast(prices))
                    .thenComparing(FEATURED);
        }
        List<Entry> matches = onePerModel(candidates.stream()
                .filter(e -> offers.containsKey(e.id()))
                .sorted(order)
                .toList());
        return new PageResult<>(cards(slice(matches, page, size), offers), page, size, matches.size());
    }

    /**
     * Từ khóa đã sửa lỗi gõ khi có từ không có trong catalog nhưng gần giống một từ có ("samsumg" → "samsung");
     * {@code null} khi không phải sửa.
     */
    public String correctedQuery(String query) {
        return search.query(query).corrected();
    }

    public CatalogFacets facets(String query, String category) {
        return facets(query, category, CatalogFilter.ALL);
    }

    /**
     * Bộ lọc hợp với danh mục đang xem (màn hình lọc theo kích thước, độ phân giải; điện thoại theo RAM, bộ nhớ trong…).
     * Số đếm theo model.
     */
    public CatalogFacets facets(String query, String category, CatalogFilter filters) {
        List<Entry> entries = search.find(search.query(query), category, e -> true);
        return CatalogFiltering.facets(
                entries,
                CatalogFiltering.profileFor(index.get(), category, entries),
                filters,
                brands().stream().collect(Collectors.toMap(Brand::code, Brand::name, (a, b) -> a)),
                suppliers().stream().collect(Collectors.toMap(Supplier::id, Supplier::name, (a, b) -> a)));
    }

    public List<ProductCard> featured(int limit) {
        return cards(onePerModel(index.get().entries().stream().sorted(FEATURED).toList()).stream()
                .limit(limit)
                .toList());
    }

    /** Sản phẩm cùng danh mục, còn hàng và giá gần nhất trước. */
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
                        .filter(e -> s.category(e.categoryKey()).id().equals(product.categoryId()))
                        .sorted(order)
                        .toList())
                .stream()
                .limit(limit)
                .toList());
    }

    /** Bảng so giá: model có từ hai nhà bán, mỗi nhà bán một chào bán. */
    public PageResult<ComparisonRow> comparison(String category, int page, int size) {
        checkPage(page, size);
        Snapshot s = index.get();
        List<Entry> matches =
                onePerModel(search.find(CatalogSearch.Query.ALL, category, e -> e.retailerCount() >= 2).stream()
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
                        card, Offer.onePerRetailer(offers.getOrDefault(Long.valueOf(card.id()), List.of()), null)))
                .toList();
        return new PageResult<>(rows, page, size, matches.size());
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

    private List<ProductCard> cards(List<Entry> entries) {
        return cards(entries, null);
    }

    /** Thẻ sản phẩm; giá là chào bán tốt nhất của cả model, hoặc chào bán đã chọn sẵn (lọc theo nhà bán). */
    private List<ProductCard> cards(List<Entry> entries, Map<String, Offer> selectedOffers) {
        if (entries.isEmpty()) return List.of();
        Snapshot s = index.get();
        Map<String, Offer> bestOfProduct = selectedOffers != null ? Map.of() : bestOffers(s, entries);
        return entries.stream()
                .map(e -> {
                    Category category = s.category(e.categoryKey());
                    Category top = s.topCategory(e.categoryKey());
                    Offer best = selectedOffers != null
                            ? selectedOffers.get(e.id())
                            : s.sameModel(e.key()).stream()
                                    .map(member -> bestOfProduct.get(Long.toString(member)))
                                    .filter(Objects::nonNull)
                                    .min(Offer.BEST)
                                    .orElse(Offer.none(e.id()));
                    return new ProductCard(
                            e.id(),
                            e.name(),
                            e.brand(),
                            category.id(),
                            category.name(),
                            category.icon(),
                            firstImage(e),
                            e.retailerCount(),
                            best,
                            s.modelConfig(e.key()).label(),
                            s.variantCount(e.key()),
                            top.id(),
                            top.name());
                })
                .toList();
    }

    private Map<String, Offer> bestOffers(Snapshot s, List<Entry> entries) {
        Set<Long> keys = new HashSet<>();
        for (Entry e : entries) keys.addAll(s.sameModel(e.key()));
        return catalog.bestOffers(keys).stream()
                .collect(Collectors.toMap(Offer::productId, Function.identity(), (a, b) -> a));
    }

    private String firstImage(Entry e) {
        return ProductContent.images(index.get().imageOfModel(e.key()), List.of()).stream()
                .findFirst()
                .map(ProductContent::thumbnail)
                .orElse(null);
    }

    // ---- Chi tiết, so sánh ----

    public Optional<Product> find(String id) {
        return details.find(id);
    }

    public Product product(String id) {
        return find(id).orElseThrow(ApiException::missing);
    }

    public List<Warranty> warranties(Product product) {
        return details.warranties(product);
    }

    public List<SpecSection> specSections(List<Spec> specs) {
        return SpecGroups.sections(specs);
    }

    public Comparison compare(List<String> ids) {
        return comparison.compare(ids);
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

    /** Mã sản phẩm web theo gold_key; khoá lạ hoặc không còn trong catalog thì không có trong kết quả. */
    public Map<String, String> productIdsByGold(Collection<String> goldKeys) {
        return catalog.keysByGold("products", goldSet(goldKeys));
    }

    /** Mã tin đăng web (dùng cho giỏ hàng) theo gold_key của tin đăng. */
    public Map<String, String> offerIdsByGold(Collection<String> goldKeys) {
        return catalog.keysByGold("product_listings", goldSet(goldKeys));
    }

    private static Set<String> goldSet(Collection<String> goldKeys) {
        return goldKeys.stream()
                .filter(k -> k != null && k.matches("[0-9a-f]{64}"))
                .limit(50)
                .collect(Collectors.toCollection(LinkedHashSet::new));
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

    // ---- Chào bán ----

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

    /**
     * Gợi ý theo bộ lọc khi không có AI: chào bán còn hàng theo danh mục, ngân sách, hãng và RAM/ổ cứng mong muốn; bỏ máy
     * trưng bày. Mỗi model một kết quả (chào bán rẻ nhất trong ngân sách). Có ngân sách thì ưu tiên sản phẩm giá từ
     * {@link #BUDGET_FLOOR} ngân sách trở lên (tránh phụ kiện vài chục nghìn đứng đầu), trong mỗi nhóm xếp theo nổi bật
     * (nhiều nhà bán, còn hàng, có ảnh).
     */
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
        String brand = preferences.containsKey("brand") ? Brand.codeOf(preferences.get("brand")) : null;
        if (brand != null && brand.isEmpty()) throw ApiException.invalid("Tên hãng không hợp lệ.");
        Set<Long> inCategory = categories;
        BigDecimal floor = maxBudget == null ? null : maxBudget.multiply(BUDGET_FLOOR);
        Comparator<Entry> order = floor == null
                ? FEATURED
                : Comparator.comparing((Entry e) -> e.buyablePrice().compareTo(floor) < 0)
                        .thenComparing(FEATURED);
        List<Entry> candidates = onePerModel(s.entries().stream()
                .filter(e -> e.inStock() && e.buyablePrice() != null && !e.displayUnit())
                .filter(e -> inCategory == null || (e.categoryKey() != null && inCategory.contains(e.categoryKey())))
                .filter(e -> maxBudget == null || e.buyablePrice().compareTo(maxBudget) <= 0)
                .filter(e -> brand == null || brand.equals(Brand.codeOf(e.brand())))
                .filter(e -> specs.stream().allMatch(m -> m.matches(e.config())))
                .sorted(order)
                .toList());
        List<Offer> found = new ArrayList<>();
        for (int from = 0; from < candidates.size() && found.size() < limit; from += RECOMMEND_BATCH) {
            List<Entry> batch = candidates.subList(from, Math.min(from + RECOMMEND_BATCH, candidates.size()));
            Map<String, Offer> cheapest =
                    cheapestBuyable(batch.stream().map(Entry::key).toList(), maxBudget);
            for (Entry entry : batch) {
                Offer offer = cheapest.get(entry.id());
                if (offer != null && found.size() < limit) found.add(offer);
            }
        }
        return List.copyOf(found);
    }

    /**
     * Chào bán mua được (còn hàng, có giá, không phải máy trưng bày) trong ngân sách của từng sản phẩm, rẻ nhất trước;
     * sản phẩm không có chào bán nào như vậy thì không có trong kết quả.
     */
    public Map<String, List<Offer>> buyableOffers(Collection<String> productIds, BigDecimal maxBudget) {
        List<Long> keys = productIds.stream()
                .map(CatalogRepository::key)
                .filter(Objects::nonNull)
                .distinct()
                .limit(SQL_BATCH)
                .toList();
        Map<String, List<Offer>> result = new LinkedHashMap<>();
        for (Offer offer : catalog.buyableOffers(keys, maxBudget))
            if (!offer.displayUnit())
                result.computeIfAbsent(offer.productId(), k -> new ArrayList<>())
                        .add(offer);
        return result;
    }

    private Map<String, Offer> cheapestBuyable(List<Long> keys, BigDecimal maxBudget) {
        Map<String, Offer> cheapest = new HashMap<>();
        for (Offer offer : catalog.buyableOffers(keys, maxBudget))
            if (!offer.displayUnit()) cheapest.putIfAbsent(offer.productId(), offer);
        return cheapest;
    }

    /**
     * Danh mục được nhắc trong câu nhu cầu ("laptop cho sinh viên" → Laptop), dùng khi khách không chọn danh mục. Tên
     * dài khớp trước; bỏ tên quá ngắn như "RAM", "CPU" vì dễ trùng ý khác. Không nhận ra thì null.
     */
    public String categoryIn(String text) {
        if (text == null || text.isBlank()) return null;
        String sentence = " " + words(text) + " ";
        String best = null;
        int bestLength = 0;
        for (Category category : categories()) {
            if (category.code() == null) continue;
            List<String> names = new ArrayList<>(CATEGORY_ALIASES.getOrDefault(category.code(), List.of()));
            names.add(words(category.name()));
            for (String name : names)
                if (name.length() >= 4 && name.length() > bestLength && sentence.contains(" " + name + " ")) {
                    best = category.id();
                    bestLength = name.length();
                }
        }
        return best;
    }

    private static String words(String text) {
        return Formats.normalize(text).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    // ---- Phân trang ----

    private static void checkPage(int page, int size) {
        if (page < 0 || page > 100_000 || size < 1 || size > MAX_PAGE_SIZE)
            throw ApiException.invalid("Phân trang không hợp lệ.");
    }

    private static <T> List<T> slice(List<T> all, int page, int size) {
        int start = (int) Math.min((long) page * size, all.size());
        return all.subList(start, Math.min(start + size, all.size()));
    }
}
