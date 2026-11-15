package vn.nhom05.smartstore.product.service;

import java.math.BigDecimal;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.common.CatalogLabels;
import vn.nhom05.smartstore.common.Formats;
import vn.nhom05.smartstore.product.dto.Category;
import vn.nhom05.smartstore.product.dto.ComparisonRow;
import vn.nhom05.smartstore.product.dto.Offer;
import vn.nhom05.smartstore.product.dto.PageResult;
import vn.nhom05.smartstore.product.dto.PricePoint;
import vn.nhom05.smartstore.product.dto.Product;
import vn.nhom05.smartstore.product.dto.ProductCard;
import vn.nhom05.smartstore.product.dto.Supplier;
import vn.nhom05.smartstore.product.dto.SupplierOffer;
import vn.nhom05.smartstore.product.repository.CatalogRepository;
import vn.nhom05.smartstore.product.repository.CatalogRepository.SpecFilter;
import vn.nhom05.smartstore.product.service.CatalogIndex.Entry;
import vn.nhom05.smartstore.product.service.CatalogIndex.Snapshot;

/**
 * Nghiệp vụ catalog dùng chung cho trang HTML, API JSON, giỏ hàng và các provider đề xuất/chat.
 * Tìm kiếm, lọc, sắp xếp, đếm chạy trên CatalogIndex; mỗi trang chỉ đọc database cho đúng các sản phẩm hiển thị.
 */
@Service
public class CatalogService {
    private static final Set<String> SORTS = Set.of("featured", "price-asc", "price-desc");
    private static final int MAX_PAGE_SIZE = 100;

    /** Nổi bật: nhiều nhà bán (so sánh được) trước, rồi còn hàng, có ảnh, mới cập nhật. */
    private static final Comparator<Entry> FEATURED = Comparator.comparingInt(Entry::retailerCount)
            .reversed()
            .thenComparing(Entry::inStock, Comparator.reverseOrder())
            .thenComparing(e -> e.imageUrl() != null, Comparator.reverseOrder())
            .thenComparing(Entry::observedAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparingLong(Entry::key);

    /** Tên thông số mà pipeline dùng cho RAM/ổ cứng (thông số thô), dùng khi lọc đề xuất theo cấu hình. */
    private static final Map<String, List<String>> SPEC_NAMES = Map.of(
            "ram", List.of("Dung lượng RAM", "Bộ nhớ RAM", "RAM"),
            "storage", List.of("Ổ cứng", "Dung lượng ổ cứng", "Bộ nhớ trong", "Dung lượng lưu trữ", "Loại ổ cứng"));

    private final CatalogRepository catalog;
    private final CatalogIndex index;

    public CatalogService(CatalogRepository catalog, CatalogIndex index) {
        this.catalog = catalog;
        this.index = index;
    }

    // ---- Danh mục và nhà bán ----

    /** Danh mục con đang có sản phẩm (nhiều sản phẩm trước) và mục "Chưa phân loại" nếu có. */
    public List<Category> categories() {
        Snapshot s = index.get();
        List<Category> list = new ArrayList<>(s.categoryByKey().values().stream()
                .filter(c -> c.parentId() != null && c.productCount() > 0)
                .sorted(Comparator.comparingLong(Category::productCount)
                        .reversed()
                        .thenComparing(Category::name))
                .toList());
        long uncategorized =
                s.entries().stream().filter(e -> e.categoryKey() == null).count();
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

    /** Tên hiển thị của danh mục (cả nhóm lớn); null nếu không có. */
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

    /**
     * Các sản phẩm nhà bán đang bán (lọc, sắp xếp, đếm trên chỉ mục), kèm chào bán của chính nhà bán đó.
     * Chỉ đọc database cho các sản phẩm của trang hiện tại.
     */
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

    private static String firstImage(Entry e) {
        return ProductContent.images(e.imageUrl(), List.of()).stream()
                .findFirst()
                .orElse(null);
    }

    // ---- Danh sách, tìm kiếm, so sánh ----

    public PageResult<ProductCard> page(
            String query, String category, String sort, boolean inStock, int page, int size) {
        checkPage(page, size);
        if (query.length() > 200) throw ApiException.invalid("Từ khóa tối đa 200 ký tự.");
        if (!SORTS.contains(sort)) throw ApiException.invalid("Kiểu sắp xếp không hợp lệ.");
        List<Entry> matches = matching(query, category, e -> !inStock || e.inStock()).stream()
                .sorted(order(sort))
                .toList();
        return new PageResult<>(cards(slice(matches, page, size)), page, size, matches.size());
    }

    public List<ProductCard> featured(int limit) {
        return cards(
                index.get().entries().stream().sorted(FEATURED).limit(limit).toList());
    }

    /** Sản phẩm cùng danh mục, trừ chính nó. */
    public List<ProductCard> related(Product product, int limit) {
        Long category = CatalogRepository.key(product.categoryId());
        if (category == null) return List.of();
        return cards(index.get().entries().stream()
                .filter(e -> Objects.equals(e.categoryKey(), category) && !e.id().equals(product.id()))
                .sorted(FEATURED)
                .limit(limit)
                .toList());
    }

    /** Sản phẩm bán ở từ hai nhà bán trở lên, kèm chào bán của từng nhà. */
    public PageResult<ComparisonRow> comparison(String category, int page, int size) {
        checkPage(page, size);
        List<Entry> matches = matching("", category, e -> e.retailerCount() >= 2).stream()
                .sorted(FEATURED)
                .toList();
        List<Entry> shown = slice(matches, page, size);
        Map<String, List<Offer>> offers = catalog
                .offersOfProducts(shown.stream().map(Entry::key).toList())
                .stream()
                .filter(Offer::active)
                .collect(Collectors.groupingBy(Offer::productId));
        List<ComparisonRow> rows = cards(shown).stream()
                .map(card -> new ComparisonRow(card, offers.getOrDefault(card.id(), List.of())))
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

    /** Rỗng: mọi danh mục; "none": chưa phân loại; nhóm lớn: gồm cả danh mục con; mã lạ: không khớp gì. */
    private static Predicate<Entry> categoryFilter(Snapshot s, String category) {
        if (category == null || category.isBlank()) return e -> true;
        if (category.equals(CatalogLabels.UNCATEGORIZED_ID)) return e -> e.categoryKey() == null;
        Long key = CatalogRepository.key(category);
        if (key == null) return e -> false;
        Set<Long> keys = new HashSet<>(s.childrenByKey().getOrDefault(key, List.of()));
        keys.add(key);
        return e -> e.categoryKey() != null && keys.contains(e.categoryKey());
    }

    private static Comparator<Entry> order(String sort) {
        return switch (sort) {
            case "price-asc" -> Comparator.comparing(Entry::minPrice, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(FEATURED);
            case "price-desc" -> Comparator.comparing(Entry::minPrice, Comparator.nullsLast(Comparator.reverseOrder()))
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

    /** Thẻ sản phẩm theo đúng thứ tự đầu vào; một truy vấn lấy chào bán tốt nhất cho cả trang. */
    private List<ProductCard> cards(List<Entry> entries) {
        if (entries.isEmpty()) return List.of();
        Snapshot s = index.get();
        Map<String, Offer> best = catalog
                .bestOffers(entries.stream().map(Entry::key).toList())
                .stream()
                .collect(Collectors.toMap(Offer::productId, Function.identity(), (a, b) -> a));
        return entries.stream()
                .map(e -> {
                    Category category =
                            e.categoryKey() == null ? null : s.categoryByKey().get(e.categoryKey());
                    return new ProductCard(
                            e.id(),
                            e.name(),
                            e.brand(),
                            category == null ? CatalogLabels.UNCATEGORIZED_ID : category.id(),
                            category == null ? CatalogLabels.UNCATEGORIZED_NAME : category.name(),
                            category == null ? "store" : category.icon(),
                            firstImage(e),
                            e.retailerCount(),
                            best.getOrDefault(e.id(), Offer.none(e.id())));
                })
                .toList();
    }

    // ---- Chi tiết sản phẩm và chào bán ----

    public Optional<Product> find(String id) {
        Long key = CatalogRepository.key(id);
        if (key == null) return Optional.empty();
        return catalog.product(key).map(row -> {
            Category category = row.categoryKey() == null
                    ? null
                    : index.get().categoryByKey().get(row.categoryKey());
            return new Product(
                    Long.toString(row.key()),
                    row.name(),
                    row.brand(),
                    category == null ? CatalogLabels.UNCATEGORIZED_ID : category.id(),
                    category == null ? CatalogLabels.UNCATEGORIZED_NAME : category.name(),
                    category == null ? "store" : category.icon(),
                    ProductContent.descriptionHtml(row.description(), row.name()),
                    ProductContent.images(row.imageUrl(), catalog.listingImages(row.key())),
                    ProductContent.specs(catalog.specs(row.key())),
                    catalog.offersOfProduct(row.key()).stream()
                            .filter(Offer::active)
                            .toList());
        });
    }

    public Product product(String id) {
        return find(id).orElseThrow(ApiException::missing);
    }

    /** Tên sản phẩm từ chỉ mục (không truy vấn database); null nếu sản phẩm không còn bán. */
    public String productName(String id) {
        Long key = CatalogRepository.key(id);
        Entry entry = key == null ? null : index.get().byKey().get(key);
        return entry == null ? null : entry.name();
    }

    public boolean productExists(String id) {
        Long key = CatalogRepository.key(id);
        return key != null && !catalog.activeProducts(List.of(key)).isEmpty();
    }

    /** Giữ các mã là sản phẩm đang bán, theo thứ tự ban đầu (lọc mã do AI trả về). */
    public List<String> activeProducts(List<String> ids) {
        Map<String, Long> keys = ids.stream()
                .filter(id -> CatalogRepository.key(id) != null)
                .collect(Collectors.toMap(id -> id, CatalogRepository::key, (a, b) -> a));
        Set<Long> active = catalog.activeProducts(new LinkedHashSet<>(keys.values()));
        return ids.stream()
                .filter(id -> keys.containsKey(id) && active.contains(keys.get(id)))
                .distinct()
                .toList();
    }

    /** includeInactive=true dùng cho giỏ hàng và đối chiếu sự kiện, khi chào bán có thể đã ngừng hiển thị. */
    public Offer offer(String id, boolean includeInactive) {
        Long key = CatalogRepository.key(id);
        if (key == null) throw ApiException.missing();
        return catalog.offer(key).filter(o -> includeInactive || o.active()).orElseThrow(ApiException::missing);
    }

    /** Chào bán theo mã (kể cả đang ẩn); mã không còn tồn tại thì bỏ qua. */
    public Map<String, Offer> offers(Collection<String> ids) {
        List<Long> keys = ids.stream()
                .map(CatalogRepository::key)
                .filter(Objects::nonNull)
                .toList();
        return catalog.offers(keys).stream().collect(Collectors.toMap(Offer::id, Function.identity()));
    }

    public List<PricePoint> history(String offerId) {
        offer(offerId, false);
        return catalog.priceHistory(CatalogRepository.key(offerId));
    }

    /** Link trang nhà bán; chỉ chấp nhận https để không chuyển người dùng tới link lạ. */
    public URI sourceUrl(String offerId) {
        URI url = URI.create(offer(offerId, false).sourceUrl());
        if (!"https".equalsIgnoreCase(url.getScheme()) || url.getHost() == null || url.getUserInfo() != null)
            throw ApiException.invalid("Link nguồn không hợp lệ.");
        return url;
    }

    /**
     * Chào bán rẻ nhất còn hàng theo điều kiện đề xuất. preferences: brand, ram, storage.
     * Danh mục là nhóm lớn thì gồm cả danh mục con; danh mục không tồn tại báo 400.
     */
    public List<Offer> recommendable(
            String categoryId, BigDecimal maxBudget, Map<String, String> preferences, int limit) {
        Set<Long> categories = null;
        if (categoryId != null) {
            Long key = CatalogRepository.key(categoryId);
            Snapshot s = index.get();
            if (key == null || !s.categoryByKey().containsKey(key))
                throw ApiException.invalid("Danh mục không tồn tại.");
            categories = new HashSet<>(s.childrenByKey().getOrDefault(key, List.of()));
            categories.add(key);
        }
        List<SpecFilter> specs = preferences.entrySet().stream()
                .filter(e -> SPEC_NAMES.containsKey(e.getKey()))
                .map(e -> new SpecFilter(SPEC_NAMES.get(e.getKey()), e.getValue()))
                .toList();
        return catalog.recommendable(categories, maxBudget, preferences.get("brand"), specs, limit);
    }
}
