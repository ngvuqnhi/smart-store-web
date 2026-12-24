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
import vn.nhom05.smartstore.product.dto.ProductBrief;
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
 * Cửa vào catalog cho controller và các chức năng khác. Danh sách, danh mục, hãng, nhà bán và thẻ sản phẩm xử lý ở
 * đây; tìm kiếm ({@link CatalogSearch}), bộ lọc ({@link CatalogFiltering}), chi tiết ({@link ProductDetails}) và so
 * sánh ({@link ProductComparison}) nằm ở lớp riêng.
 */
@Service
public class CatalogService {
    private static final int MAX_PAGE_SIZE = 100;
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

    /** Sản phẩm của một nhà bán: như danh sách lọc theo nhà bán đó (mỗi model một dòng, giá của nhà bán đó). */
    public PageResult<SupplierOffer> supplierOffers(String id, int page, int size) {
        String supplierId = supplier(id).id();
        PageResult<ProductCard> cards = page(
                "",
                null,
                CatalogOrder.FEATURED_SORT,
                page,
                size,
                new CatalogFilter(null, null, null, null, null, supplierId, null, null, null));
        List<SupplierOffer> rows = cards.items().stream()
                .map(card -> new SupplierOffer(card.bestOffer(), card.name(), card.imageUrl()))
                .toList();
        return new PageResult<>(rows, page, size, cards.total());
    }

    // ---- Danh sách sản phẩm, tìm kiếm, bộ lọc ----

    public PageResult<ProductCard> page(String query, String category, String sort, int page, int size) {
        return page(query, category, sort, page, size, CatalogFilter.ALL);
    }

    /**
     * Một trang thẻ sản phẩm, mỗi model một thẻ. Có từ khóa và sắp "nổi bật" thì sản phẩm khớp sát hơn lên trước. Lọc
     * theo nhà bán thì giá và thứ tự theo chào bán của nhà bán đó.
     */
    public PageResult<ProductCard> page(
            String query, String category, String sort, int page, int size, CatalogFilter filters) {
        checkPage(page, size);
        CatalogOrder.check(sort);
        CatalogSearch.Query q = search.query(query);
        List<Entry> candidates = search.find(q, category, e -> CatalogFiltering.matches(e, filters));
        Comparator<Entry> relevance = CatalogSearch.relevance(q, candidates, FEATURED);
        boolean byRelevance = relevance != null && sort.equals(CatalogOrder.FEATURED_SORT);
        if (!filters.supplier().isEmpty())
            return supplierPage(candidates, filters, sort, page, size, byRelevance ? relevance : null);
        List<Entry> matches = onePerModel(candidates.stream()
                .filter(e -> filters.acceptsPrice(e.shownPrice()))
                .sorted(byRelevance ? relevance : CatalogOrder.of(sort))
                .toList());
        return new PageResult<>(cards(slice(matches, page, size)), page, size, matches.size());
    }

    private PageResult<ProductCard> supplierPage(
            List<Entry> candidates,
            CatalogFilter filters,
            String sort,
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
        Snapshot s = index.get();
        for (int start = 0; start < keys.size(); start += SQL_BATCH)
            for (Offer offer :
                    catalog.retailerOffers(retailer, keys.subList(start, Math.min(start + SQL_BATCH, keys.size()))))
                if (s.current(offer) && filters.acceptsPrice(offer.price()))
                    // Như trang chi tiết: sản phẩm có hai tin ở nhà bán này thì lấy tin tốt nhất (có giá, máy mới).
                    offers.merge(offer.productId(), offer, (a, b) -> Offer.BEST.compare(a, b) <= 0 ? a : b);
        Comparator<Entry> order = relevance != null ? relevance : FEATURED;
        if (!sort.equals(CatalogOrder.FEATURED_SORT)) {
            Comparator<BigDecimal> prices =
                    sort.equals(CatalogOrder.PRICE_ASC) ? Comparator.naturalOrder() : Comparator.reverseOrder();
            order = Comparator.comparing((Entry e) -> offers.get(e.id()).price(), Comparator.nullsLast(prices))
                    .thenComparing(FEATURED);
        }
        // Mỗi model một thẻ: sản phẩm có chào bán tốt nhất của nhà bán trong model (có giá, máy mới), không lấy tin
        // chưa
        // có giá hay máy trưng bày khi cùng model có tin tốt hơn; rồi mới xếp theo thứ tự đã chọn.
        Map<Object, Entry> perModel = new HashMap<>();
        for (Entry e : candidates.stream()
                .filter(e -> offers.containsKey(e.id()))
                .sorted(order)
                .toList())
            perModel.merge(
                    e.groupKey() == null ? e.key() : "g" + e.groupKey(),
                    e,
                    (a, b) -> Offer.BEST.compare(offers.get(b.id()), offers.get(a.id())) < 0 ? b : a);
        List<Entry> matches = perModel.values().stream().sorted(order).toList();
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
        // Số của mỗi lựa chọn tính trên kết quả của các bộ lọc đang chọn khác (kể cả nhà bán, khoảng giá), như danh
        // sách
        // sẽ ra khi chọn thêm lựa chọn đó.
        Map<CatalogFilter, List<Entry>> narrowed = new HashMap<>();
        Function<String, List<Entry>> byFilter =
                key -> narrowed.computeIfAbsent(filters.without(key), f -> narrowed(entries, f));
        Function<String, List<Entry>> entriesFor = byFilter;
        Function<Entry, List<String>> suppliersOf = CatalogFiltering::suppliers;
        if (filters.minPrice() != null || filters.maxPrice() != null) {
            // Đang lọc giá: chọn một nhà bán thì giá xét là giá chào bán của nhà bán đó, nên đếm theo từng nhà bán.
            CatalogFilter anyPrice = new CatalogFilter(
                            filters.brand(),
                            filters.ram(),
                            filters.storage(),
                            filters.cpu(),
                            filters.gpu(),
                            null,
                            null,
                            null)
                    .withTraits(filters.traits());
            List<Entry> unpriced = narrowed(entries, anyPrice);
            Map<String, Set<String>> pricedAt = new HashMap<>();
            for (Supplier supplier : suppliers()) {
                CatalogFilter atSupplier = new CatalogFilter(
                                filters.brand(),
                                filters.ram(),
                                filters.storage(),
                                filters.cpu(),
                                filters.gpu(),
                                supplier.id(),
                                filters.minPrice(),
                                filters.maxPrice())
                        .withTraits(filters.traits());
                for (Entry e : narrowed(unpriced, atSupplier))
                    pricedAt.computeIfAbsent(e.id(), k -> new HashSet<>()).add(supplier.id());
            }
            entriesFor = key -> key.equals(FilterProfiles.SUPPLIER) ? unpriced : byFilter.apply(key);
            suppliersOf = e -> List.copyOf(pricedAt.getOrDefault(e.id(), Set.of()));
        }
        return CatalogFiltering.facets(
                entriesFor,
                suppliersOf,
                CatalogFiltering.profileFor(index.get(), category, entries),
                filters,
                brands().stream().collect(Collectors.toMap(Brand::code, Brand::name, (a, b) -> a)),
                suppliers().stream().collect(Collectors.toMap(Supplier::id, Supplier::name, (a, b) -> a)));
    }

    /** Sản phẩm thỏa bộ lọc như trang danh sách: lọc theo nhà bán thì xét giá chào bán hiện tại của nhà bán đó. */
    private List<Entry> narrowed(List<Entry> entries, CatalogFilter filters) {
        List<Entry> matching = entries.stream()
                .filter(e -> CatalogFiltering.matches(e, filters))
                .toList();
        if (filters.supplier().isEmpty())
            return matching.stream()
                    .filter(e -> filters.acceptsPrice(e.shownPrice()))
                    .toList();
        Long retailer = CatalogRepository.key(filters.supplier());
        if (retailer == null) return List.of();
        List<Long> keys = matching.stream()
                .filter(e -> e.soldBy(retailer))
                .map(Entry::key)
                .toList();
        Snapshot s = index.get();
        Set<String> offered = new HashSet<>();
        for (int start = 0; start < keys.size(); start += SQL_BATCH)
            for (Offer offer :
                    catalog.retailerOffers(retailer, keys.subList(start, Math.min(start + SQL_BATCH, keys.size()))))
                if (s.current(offer) && filters.acceptsPrice(offer.price())) offered.add(offer.productId());
        return matching.stream().filter(e -> offered.contains(e.id())).toList();
    }

    public List<ProductCard> featured(int limit) {
        return cards(onePerModel(index.get().entries().stream().sorted(FEATURED).toList()).stream()
                .limit(limit)
                .toList());
    }

    /** Sản phẩm cùng danh mục, có giá và giá gần nhất trước. */
    public List<ProductCard> related(Product product, int limit) {
        if (CatalogRepository.key(product.categoryId()) == null) return List.of();
        Snapshot s = index.get();
        Set<Long> sameModel = new HashSet<>(s.sameModel(Long.parseLong(product.id())));
        Offer own = product.ownOffer();
        double price = own == null || own.price() == null ? 0 : own.price().doubleValue();
        Comparator<Entry> order = Comparator.comparing(Entry::priced, Comparator.reverseOrder())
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
                .filter(s::current)
                .collect(Collectors.groupingBy(o -> rowOf.get(Long.valueOf(o.productId()))));
        List<ProductCard> cards = cards(shown);
        List<ComparisonRow> rows = new ArrayList<>();
        for (int i = 0; i < shown.size(); i++)
            // Mỗi nhà bán một ô, chọn như trang chi tiết của sản phẩm mà thẻ mở.
            rows.add(new ComparisonRow(
                    cards.get(i),
                    Offer.onePerRetailer(
                            offers.getOrDefault(shown.get(i).key(), List.of()),
                            cards.get(i).id())));
        return new PageResult<>(rows, page, size, matches.size());
    }

    /**
     * Thẻ theo mã đã lưu (yêu thích); mã của sản phẩm không còn nơi bán mà có sản phẩm mới cùng link thì nhận thẻ của
     * sản phẩm mới. Khóa kết quả vẫn là mã đã lưu.
     */
    public Map<String, ProductCard> cardsOf(Collection<String> ids) {
        Snapshot s = index.get();
        Map<String, Entry> entryOf = new LinkedHashMap<>();
        for (String id : ids) {
            Long key = CatalogRepository.key(id);
            Entry entry = key == null ? null : s.byKey().get(s.resolve(key));
            if (entry != null) entryOf.putIfAbsent(id, entry);
        }
        List<String> keys = List.copyOf(entryOf.keySet());
        List<ProductCard> cards = cards(List.copyOf(entryOf.values()), pageBestOffers(s, entryOf.values()));
        Map<String, ProductCard> result = new LinkedHashMap<>();
        for (int i = 0; i < keys.size(); i++) result.put(keys.get(i), cards.get(i));
        return result;
    }

    /**
     * Sản phẩm AI gợi ý, đọc lại từ catalog của web: thẻ như {@link #cardsOf} và cấu hình chính đọc từ thông số. Mã
     * không còn trong catalog (sản phẩm đã ẩn vì không còn nơi bán) thì không có trong kết quả.
     */
    public Map<String, ProductBrief> briefsOf(Collection<String> ids) {
        Snapshot s = index.get();
        Map<String, ProductBrief> result = new LinkedHashMap<>();
        cardsOf(ids).forEach((id, card) -> {
            long key = Long.parseLong(card.id());
            ProductConfig config = s.modelConfig(key);
            List<String> specs = new ArrayList<>();
            if (config.cpu() != null) specs.add(ProductConfig.cpuLabel(config.cpu()));
            if (config.ramGb() != null) specs.add("RAM " + config.ramGb() + " GB");
            if (config.storageGb() != null) specs.add("Lưu trữ " + Formats.capacity(config.storageGb()));
            Entry entry = s.byKey().get(key);
            String screen = entry == null ? null : entry.traits().get(ProductTraits.SCREEN);
            if (screen != null) specs.add("Màn hình " + screen + " inch");
            result.put(id, new ProductBrief(card, specs));
        });
        return result;
    }

    private List<ProductCard> cards(List<Entry> entries) {
        return cards(entries, null);
    }

    /** Thẻ sản phẩm; giá là chào bán tốt nhất của cả model, hoặc chào bán đã chọn sẵn (lọc theo nhà bán). */
    private List<ProductCard> cards(List<Entry> entries, Map<String, Offer> selectedOffers) {
        if (entries.isEmpty()) return List.of();
        Snapshot s = index.get();
        Map<Long, List<Offer>> offersOfProduct = selectedOffers != null ? Map.of() : offersOfModels(s, entries);
        return entries.stream()
                .map(model -> {
                    List<Offer> offers = s.sameModel(model.key()).stream()
                            .flatMap(member -> offersOfProduct.getOrDefault(member, List.of()).stream())
                            .toList();
                    Offer best = selectedOffers != null
                            ? selectedOffers.get(model.id())
                            : offers.stream().min(Offer.BEST).orElse(Offer.none(model.id()));
                    // Thẻ mở sản phẩm có trang chi tiết hiện đúng giá tốt nhất này: trang chi tiết ưu tiên dòng của
                    // chính sản phẩm đang xem ở nhà bán của nó, nên có khi phải mở màu/sản phẩm khác cùng model.
                    Entry e = selectedOffers != null ? model : holder(s, model, best, offers);
                    // Hãng và danh mục theo sản phẩm đã khớp bộ lọc (nhà bán giữ giá rẻ nhất có thể không ghi hãng).
                    Category category = s.category(model.categoryKey());
                    Category top = s.topCategory(model.categoryKey());
                    return new ProductCard(
                            e.id(),
                            e.name(),
                            e.brand() == null || e.brand().isBlank() ? model.brand() : e.brand(),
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

    /**
     * Giá tốt nhất ở trang chi tiết của đúng sản phẩm (mỗi nhà bán một dòng, ưu tiên dòng của sản phẩm), cho thẻ phải
     * giữ đúng sản phẩm đã lưu thay vì sản phẩm rẻ nhất cùng model.
     */
    private Map<String, Offer> pageBestOffers(Snapshot s, Collection<Entry> entries) {
        Set<Long> keys = new HashSet<>();
        for (Entry e : entries) keys.addAll(s.sameModel(e.key()));
        Map<String, Offer> byListing = new HashMap<>();
        Map<Long, List<Offer>> byProduct = new HashMap<>();
        for (Offer o : catalog.offersOfProducts(keys)) {
            if (!o.active() || !s.current(o) || byListing.putIfAbsent(o.id(), o) != null) continue;
            byProduct
                    .computeIfAbsent(Long.valueOf(o.productId()), k -> new ArrayList<>())
                    .add(o);
        }
        Map<String, Offer> best = new HashMap<>();
        for (Entry e : entries) {
            List<Offer> offers = s.sameModel(e.key()).stream()
                    .flatMap(k -> byProduct.getOrDefault(k, List.of()).stream())
                    .toList();
            best.put(
                    e.id(),
                    Offer.onePerRetailer(offers, e.id()).stream()
                            .min(Offer.BEST)
                            .orElse(Offer.none(e.id())));
        }
        return best;
    }

    /**
     * Sản phẩm mở từ thẻ: trang chi tiết của nó phải hiện đúng chào bán {@code best}. Giữ sản phẩm của thẻ nếu được;
     * không thì lấy sản phẩm cùng model, cùng danh mục trước (các nhà bán xếp cùng sản phẩm vào danh mục khác nhau).
     */
    private static Entry holder(Snapshot s, Entry model, Offer best, List<Offer> offers) {
        if (best.id() == null || pageShows(offers, model, best)) return model;
        Entry other = model;
        for (long key : s.sameModel(model.key())) {
            Entry member = s.byKey().get(key);
            if (member == null || member.retailerCount() == 0 || !pageShows(offers, member, best)) continue;
            if (Objects.equals(member.categoryKey(), model.categoryKey())) return member;
            if (other == model) other = member;
        }
        return other;
    }

    /** Trang chi tiết của {@code e} (mỗi nhà bán một dòng, ưu tiên dòng của chính nó) có giá tốt nhất là {@code best}. */
    private static boolean pageShows(List<Offer> offers, Entry e, Offer best) {
        return Offer.onePerRetailer(offers, e.id()).stream()
                .min(Offer.BEST)
                .map(o -> o.id().equals(best.id()))
                .orElse(false);
    }

    /** Chào bán đang hiển thị của mọi sản phẩm cùng model với các thẻ, theo sản phẩm; bỏ tin cũ cùng link. */
    private Map<Long, List<Offer>> offersOfModels(Snapshot s, List<Entry> entries) {
        Set<Long> keys = new HashSet<>();
        for (Entry e : entries) keys.addAll(s.sameModel(e.key()));
        Map<Long, List<Offer>> byProduct = new HashMap<>();
        Set<String> seen = new HashSet<>();
        for (Offer o : catalog.offersOfProducts(keys)) {
            if (!o.active() || !s.current(o) || !seen.add(o.id())) continue;
            byProduct
                    .computeIfAbsent(Long.valueOf(o.productId()), k -> new ArrayList<>())
                    .add(o);
        }
        return byProduct;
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

    /**
     * Các mã cùng model đã gộp so giá với sản phẩm (gồm chính nó): mở từ nhà bán nào cũng là một sản phẩm khi lưu yêu
     * thích hay so sánh. Mã lạ trả về chính nó.
     */
    public List<String> sameModelIds(String id) {
        Long key = CatalogRepository.key(id);
        if (key == null) return List.of(id);
        Snapshot s = index.get();
        long resolved = s.resolve(key);
        if (!s.byKey().containsKey(resolved)) return List.of(id);
        List<String> ids = new ArrayList<>(List.of(Long.toString(resolved)));
        for (Long member : s.sameModel(resolved)) if (member != resolved) ids.add(Long.toString(member));
        return ids;
    }

    /** Mã chuẩn để lưu: sản phẩm không còn nơi bán mà có sản phẩm mới cùng link thì lưu mã sản phẩm mới. */
    public String canonicalProductId(String id) {
        Long key = CatalogRepository.key(id);
        if (key == null) throw ApiException.missing();
        return Long.toString(index.get().resolve(key));
    }

    /**
     * Mã sản phẩm web theo gold_key (product_id của AI); khoá lạ, sai dạng sha256 hoặc không còn trong catalog thì không
     * có trong kết quả.
     */
    public Map<String, String> productIdsByGold(Collection<String> goldKeys) {
        return catalog.productKeysByGold(goldKeys.stream()
                .filter(k -> k != null && k.matches("[0-9a-f]{64}"))
                .limit(50)
                .collect(Collectors.toCollection(LinkedHashSet::new)));
    }

    // ---- Chào bán ----

    public Offer offer(String id, boolean includeInactive) {
        Long key = CatalogRepository.key(id);
        if (key == null) throw ApiException.missing();
        return catalog.offer(key).filter(o -> includeInactive || o.active()).orElseThrow(ApiException::missing);
    }

    /**
     * Chào bán theo mã đã lưu (giỏ hàng). Tin đã có tin mới hơn cùng nhà bán, cùng link thì lấy giá của tin mới; khóa
     * kết quả vẫn là mã đã lưu.
     */
    public Map<String, Offer> offers(Collection<String> ids) {
        Snapshot s = index.get();
        Map<String, Long> current = new LinkedHashMap<>();
        for (String id : ids) {
            Long key = CatalogRepository.key(id);
            if (key != null) current.putIfAbsent(id, s.newestListing().getOrDefault(key, key));
        }
        Map<Long, Offer> found = catalog.offers(List.copyOf(new LinkedHashSet<>(current.values()))).stream()
                .collect(Collectors.toMap(o -> Long.valueOf(o.id()), Function.identity(), (a, b) -> a));
        Map<String, Offer> result = new LinkedHashMap<>();
        current.forEach((id, key) -> {
            Offer offer = found.get(key);
            if (offer != null) result.put(id, offer);
        });
        return result;
    }

    /** Lịch sử giá của chào bán, gộp cả các tin cũ cùng nhà bán, cùng link. */
    public List<PricePoint> history(String offerId) {
        offer(offerId, false);
        return catalog.priceHistory(index.get().sameLink(CatalogRepository.key(offerId)));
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
