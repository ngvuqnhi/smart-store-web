package vn.nhom05.smartstore.product.service;

import java.math.BigDecimal;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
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
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.common.CatalogLabels;
import vn.nhom05.smartstore.common.Formats;
import vn.nhom05.smartstore.product.dto.Brand;
import vn.nhom05.smartstore.product.dto.Category;
import vn.nhom05.smartstore.product.dto.Comparison;
import vn.nhom05.smartstore.product.dto.ComparisonRow;
import vn.nhom05.smartstore.product.dto.Offer;
import vn.nhom05.smartstore.product.dto.PageResult;
import vn.nhom05.smartstore.product.dto.PricePoint;
import vn.nhom05.smartstore.product.dto.Product;
import vn.nhom05.smartstore.product.dto.ProductCard;
import vn.nhom05.smartstore.product.dto.Spec;
import vn.nhom05.smartstore.product.dto.Supplier;
import vn.nhom05.smartstore.product.dto.SupplierOffer;
import vn.nhom05.smartstore.product.repository.CatalogRepository;
import vn.nhom05.smartstore.product.repository.CatalogRepository.ProductRow;
import vn.nhom05.smartstore.product.repository.CatalogRepository.SpecRow;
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

    /** Số sản phẩm ứng viên mỗi lần hỏi database khi đề xuất. */
    private static final int RECOMMEND_BATCH = 50;

    /** Nổi bật: nhiều nhà bán (so sánh được) trước, rồi còn hàng, có ảnh, mới cập nhật. */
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

    // ---- Danh mục và nhà bán ----

    /**
     * Danh mục để lọc (nhiều sản phẩm trước): danh mục con có sản phẩm, danh mục không có cha nhưng có sản phẩm gắn
     * thẳng vào (danh mục gốc của nhà bán như laptop, computer_monitors), và mục "Chưa phân loại" nếu có. Nhóm lớn chỉ
     * gom danh mục con (Máy tính) thì không hiện.
     */
    public List<Category> categories() {
        Snapshot s = index.get();
        // Mã các mục (đã gộp theo tên) có sản phẩm gắn thẳng vào, không chỉ qua danh mục con.
        Set<String> withProducts = s.entries().stream()
                .map(Entry::categoryKey)
                .filter(Objects::nonNull)
                .map(s.categoryByKey()::get)
                .filter(Objects::nonNull)
                .map(Category::id)
                .collect(Collectors.toSet());
        // Nhiều khóa trỏ tới cùng một mục gộp nên lấy mỗi mục một lần.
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

    /**
     * Danh mục lớn (cấp cao nhất) chứa danh mục này, như các web bán đồ điện tử so sánh trong một danh mục: Laptop và Máy
     * tính để bàn cùng thuộc "Máy tính", CPU và card đồ họa cùng thuộc "Linh kiện máy tính". Danh mục không có cha là chính
     * nó; null nếu sản phẩm chưa phân loại.
     */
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

    /** Danh mục theo mã của pipeline, kể cả mã của mục đã gộp vào mục cùng tên; dùng cho hồ sơ sở thích. */
    public Optional<Category> categoryByCode(String code) {
        return code == null
                ? Optional.empty()
                : Optional.ofNullable(index.get().categoryByCode().get(code));
    }

    /** Thương hiệu trong catalog, nhiều model trước (mã chuẩn và cách viết gặp nhiều nhất). */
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

    /** Mã chuẩn của thương hiệu: "Lenovo", "LENOVO " đều là "lenovo"; "Cooler Master" là "cooler-master". */
    public static String brandCode(String brand) {
        if (brand == null) return "";
        return Formats.normalize(brand.trim()).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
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

    /** Ảnh nhỏ cho thẻ: ảnh của sản phẩm, hoặc của tin cùng model khi nó không có ảnh. */
    private String firstImage(Entry e) {
        return ProductContent.images(index.get().imageOfModel(e.key()), List.of()).stream()
                .findFirst()
                .map(ProductContent::thumbnail)
                .orElse(null);
    }

    // ---- Danh sách, tìm kiếm, so sánh ----

    public PageResult<ProductCard> page(
            String query, String category, String sort, boolean inStock, int page, int size) {
        checkPage(page, size);
        if (query.length() > 200) throw ApiException.invalid("Từ khóa tối đa 200 ký tự.");
        if (!SORTS.contains(sort)) throw ApiException.invalid("Kiểu sắp xếp không hợp lệ.");
        List<Entry> matches = onePerModel(matching(query, category, e -> !inStock || e.inStock()).stream()
                .sorted(order(sort))
                .toList());
        return new PageResult<>(cards(slice(matches, page, size)), page, size, matches.size());
    }

    public List<ProductCard> featured(int limit) {
        return cards(onePerModel(index.get().entries().stream().sorted(FEATURED).toList()).stream()
                .limit(limit)
                .toList());
    }

    /**
     * Mỗi model một thẻ, giữ thứ tự: các sản phẩm cùng product_group_key là cùng một model ở các nhà bán, thẻ đã ghi số
     * nơi bán và giá tốt nhất của cả model; trang chi tiết có bảng giá đủ các nhà bán.
     */
    private static List<Entry> onePerModel(List<Entry> sorted) {
        Set<Long> seen = new HashSet<>();
        return sorted.stream()
                .filter(e -> e.groupKey() == null || seen.add(e.groupKey()))
                .toList();
    }

    /**
     * Sản phẩm cùng danh mục (mục đã gộp theo tên: monitors và monitor đều là "Màn hình"), trừ chính nó và các sản phẩm
     * cùng model (đã có trong bảng so sánh giá): còn hàng trước, rồi giá gần với sản phẩm đang xem (laptop 50 triệu không
     * gợi ý laptop 15 triệu, máy chơi game 25 triệu không gợi ý chuột 125 nghìn).
     */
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

    /**
     * Mỗi model bán ở từ hai nhà bán trở lên một dòng, kèm chào bán của từng nhà, rẻ trước. Model là nhóm
     * product_group_key (pipeline tạo một sản phẩm cho mỗi trang nhà bán rồi gom cùng model vào một nhóm), hoặc một
     * sản phẩm chưa có nhóm nhưng có nhiều listing.
     */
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

    /** Rỗng: mọi danh mục; "none": chưa phân loại; nhóm lớn: gồm cả danh mục con; mã lạ: không khớp gì. */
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
                // Theo đúng giá khách thấy trên thẻ (mua được rẻ nhất), không theo giá của tin đã hết hàng.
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

    /**
     * Thẻ sản phẩm theo đúng thứ tự đầu vào, với chào bán tốt nhất của cả nhóm cùng model; một truy vấn cho cả trang.
     */
    private List<ProductCard> cards(List<Entry> entries) {
        if (entries.isEmpty()) return List.of();
        Snapshot s = index.get();
        Set<Long> keys = new HashSet<>();
        for (Entry e : entries) keys.addAll(s.sameModel(e.key()));
        Map<String, Offer> bestOfProduct = catalog.bestOffers(keys).stream()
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
                            s.sameModel(e.key()).stream()
                                    .map(member -> bestOfProduct.get(Long.toString(member)))
                                    .filter(Objects::nonNull)
                                    .min(Offer.BEST)
                                    .orElse(Offer.none(e.id())),
                            top == null ? CatalogLabels.UNCATEGORIZED_ID : top.id(),
                            top == null ? CatalogLabels.UNCATEGORIZED_NAME : top.name());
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
            // Chào bán của mọi sản phẩm cùng model (cùng product_group_key), mỗi nhà bán một dòng, giá tăng dần.
            String viewed = Long.toString(row.key());
            List<Offer> offers = onePerRetailer(
                    catalog.offersOfProducts(index.get().sameModel(row.key())).stream()
                            .filter(Offer::active)
                            .toList(),
                    viewed);
            List<SpecRow> specRows = catalog.specs(row.key());
            List<Spec> specs = ProductContent.specs(specRows);
            String specsFrom = null;
            // Nhà bán không có bảng thông số (Phong Vũ: pipeline chưa lấy) thì mượn của tin đăng cùng model ở nhà bán
            // khác (mỗi nhà bán thử một tin: các tin trùng tên của cùng nhà bán có cùng bảng thông số).
            for (Offer other : offers) {
                if (!specs.isEmpty() || other.productId().equals(viewed)) continue;
                Long otherKey = CatalogRepository.key(other.productId());
                List<Spec> borrowed = otherKey == null ? List.of() : ProductContent.specs(catalog.specs(otherKey));
                if (borrowed.isEmpty()) continue;
                specs = borrowed;
                specsFrom = other.supplierName();
            }
            // CellphoneS để trống mô tả nhưng có "điểm nổi bật" dạng HTML trong thông số.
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
                    top == null ? CatalogLabels.UNCATEGORIZED_ID : top.id(),
                    top == null ? CatalogLabels.UNCATEGORIZED_NAME : top.name());
        });
    }

    public Product product(String id) {
        return find(id).orElseThrow(ApiException::missing);
    }

    /** Ảnh của tin đăng, bỏ logo/banner của trang; không còn ảnh nào thì mượn ảnh của tin cùng model. */
    private List<String> images(ProductRow row) {
        Snapshot s = index.get();
        List<String> own = ProductContent.images(row.imageUrl(), catalog.listingImages(row.key())).stream()
                .filter(url -> !s.siteImages().contains(url))
                .toList();
        return own.isEmpty() ? ProductContent.images(s.imageOfModel(row.key()), List.of()) : own;
    }

    /**
     * Một dòng cho mỗi nhà bán, rẻ trước. Nhà bán đăng một sản phẩm nhiều lần (máy trưng bày, giá khác nhau) thì giữ tin
     * đang xem, nếu không thì tin tốt nhất (mua được, rẻ).
     */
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

    /** Tên sản phẩm từ chỉ mục (không truy vấn database); null nếu sản phẩm không còn bán. */
    public String productName(String id) {
        Long key = CatalogRepository.key(id);
        Entry entry = key == null ? null : index.get().byKey().get(key);
        return entry == null ? null : entry.name();
    }

    /**
     * Sản phẩm đang bán theo chỉ mục trong bộ nhớ (không truy vấn database): đối chiếu sự kiện, mỗi lô tới 50 sự kiện,
     * nên mỗi sự kiện một truy vấn tới database là quá chậm. Chỉ mục trễ tối đa một chu kỳ làm mới.
     */
    public boolean productExists(String id) {
        Long key = CatalogRepository.key(id);
        return key != null && index.get().byKey().containsKey(key);
    }

    /** Thẻ sản phẩm theo mã, giữ thứ tự mã truyền vào; mã không còn trong catalog bị bỏ qua (dùng cho Yêu thích). */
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

    /** Số sản phẩm so sánh tối đa cùng lúc, như các web bán đồ điện tử: bảng rộng hơn khó đọc, nhất là trên điện thoại. */
    public static final int MAX_COMPARE = 3;

    /**
     * So sánh thông số nhiều sản phẩm (theo thứ tự chọn, bỏ mã trùng, tối đa {@link #MAX_COMPARE}). Dòng "Cấu hình chính"
     * là RAM/ổ cứng web đã đọc được (cùng cách đọc với so giá); các dòng thông số ghép theo tên đã bỏ dấu vì mỗi nhà bán
     * ghi một kiểu, thông số mọi sản phẩm cùng có xếp trước.
     */
    public Comparison compare(List<String> ids) {
        List<String> unique = ids.stream()
                .map(String::trim)
                .filter(id -> !id.isEmpty())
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
        // Chia theo nhóm như trang so sánh của các web bán đồ điện tử; trong nhóm, thông số mọi sản phẩm cùng có lên
        // trước.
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

    /** Nhóm thông số và từ khóa (tên thông số đã bỏ dấu); nhóm đầu tiên có từ khóa khớp nguyên từ là nhóm của thông số. */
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

    /** Chỉ số nhóm của thông số theo tên đã chuẩn hóa ({@link #specKey}); không khớp nhóm nào là "Thông tin khác". */
    static int specGroup(String key) {
        String padded = " " + key + " ";
        for (int i = 0; i < SPEC_GROUPS.size() - 1; i++)
            for (String keyword : SPEC_GROUPS.get(i).keywords()) if (padded.contains(" " + keyword + " ")) return i;
        return SPEC_GROUPS.size() - 1;
    }

    private static void addRow(List<Comparison.Row> rows, String group, String name, List<String> values) {
        if (values.stream().allMatch(Objects::isNull)) return;
        // "16GB" và "16 GB" coi là giống nhau; thiếu thông số ở một sản phẩm cũng tính là khác.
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

    /** Khóa so khớp thông số giữa các nhà bán: bỏ dấu, chữ thường, ký tự đặc biệt thành khoảng trắng. */
    private static String specKey(String text) {
        return Formats.normalize(text).replaceAll("[^a-z0-9]+", " ").trim();
    }

    /** Giữ các mã là sản phẩm có trong catalog, theo thứ tự ban đầu (lọc mã do AI trả về). */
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
        // Pipeline lỡ để hai snapshot is_current cho một listing thì giữ dòng đầu, không làm hỏng cả giỏ hàng.
        return catalog.offers(keys).stream().collect(Collectors.toMap(Offer::id, Function.identity(), (a, b) -> a));
    }

    public List<PricePoint> history(String offerId) {
        offer(offerId, false);
        return catalog.priceHistory(CatalogRepository.key(offerId));
    }

    /** Link trang nhà bán; chỉ chấp nhận https để không chuyển người dùng tới link lạ. */
    public URI sourceUrl(String offerId) {
        URI url;
        try {
            url = URI.create(offer(offerId, false).sourceUrl());
        } catch (IllegalArgumentException | NullPointerException e) {
            // URL crawl sai định dạng (dấu cách, ký tự lạ) hoặc trống: báo 400 thay vì lỗi 500.
            throw ApiException.invalid("Link nguồn không hợp lệ.");
        }
        if (!"https".equalsIgnoreCase(url.getScheme()) || url.getHost() == null || url.getUserInfo() != null)
            throw ApiException.invalid("Link nguồn không hợp lệ.");
        return url;
    }

    /**
     * Chào bán rẻ nhất còn hàng theo điều kiện đề xuất. preferences: brand, ram, storage (ram/storage dạng 16GB, 1TB).
     * Danh mục là nhóm lớn thì gồm cả danh mục con; danh mục không tồn tại báo 400.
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
        String brand = preferences.get("brand");
        Set<Long> inCategory = categories;
        // Lọc trên chỉ mục trong bộ nhớ (còn hàng, danh mục, giá thấp nhất, thương hiệu, cấu hình), rẻ trước. Database
        // gói nhỏ đọc chậm khi dữ liệu chưa có sẵn trong bộ nhớ, nên database chỉ kiểm tra lại vài chục sản phẩm.
        List<Entry> candidates = s.entries().stream()
                .filter(e -> e.inStock() && e.buyablePrice() != null)
                .filter(e -> inCategory == null || (e.categoryKey() != null && inCategory.contains(e.categoryKey())))
                .filter(e -> maxBudget == null || e.buyablePrice().compareTo(maxBudget) <= 0)
                .filter(e -> brand == null || brand.equalsIgnoreCase(e.brand()))
                .filter(e -> specs.stream().allMatch(m -> m.matches(e.config())))
                .sorted(Comparator.comparing(Entry::buyablePrice).thenComparingLong(Entry::key))
                .toList();
        // Giá thấp nhất trong chỉ mục có thể thuộc nhà bán đã hết hàng, nên database kiểm tra chính xác từng chào bán,
        // theo lô rẻ trước; dừng khi sản phẩm kế tiếp không thể rẻ hơn kết quả thứ `limit` đã có.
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
