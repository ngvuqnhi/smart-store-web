package vn.nhom05.smartstore.product.service;

import java.math.BigDecimal;
import java.net.URI;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.common.Formats;
import vn.nhom05.smartstore.product.dto.Category;
import vn.nhom05.smartstore.product.dto.Offer;
import vn.nhom05.smartstore.product.dto.PricePoint;
import vn.nhom05.smartstore.product.dto.Product;
import vn.nhom05.smartstore.product.dto.ProductPage;
import vn.nhom05.smartstore.product.dto.Supplier;
import vn.nhom05.smartstore.product.dto.Variant;
import vn.nhom05.smartstore.product.repository.CatalogRepository;
import vn.nhom05.smartstore.product.repository.CatalogRepository.ProductRow;

/** Nghiệp vụ catalog dùng chung cho trang HTML, API JSON và các provider đề xuất/chat. */
@Service
public class CatalogService {
    private static final Set<String> SORTS = Set.of("featured", "price-asc", "price-desc");

    private final CatalogRepository catalog;

    public CatalogService(CatalogRepository catalog) {
        this.catalog = catalog;
    }

    public List<Category> categories() {
        return catalog.categories();
    }

    public List<Supplier> suppliers() {
        return catalog.suppliers();
    }

    public Supplier supplier(String id) {
        return suppliers().stream().filter(s -> s.id().equals(id)).findFirst().orElseThrow(ApiException::missing);
    }

    /** includeInactive=true dùng cho giỏ hàng và đối chiếu sự kiện, khi chào bán có thể đã ngừng hiển thị. */
    public Offer offer(String id, boolean includeInactive) {
        return catalog.offer(id).filter(o -> includeInactive || o.active()).orElseThrow(ApiException::missing);
    }

    public List<Offer> offers(String variantId) {
        return catalog.offersByVariant(variantId).stream().filter(Offer::active).toList();
    }

    public List<PricePoint> history(String offerId) {
        offer(offerId, false);
        return catalog.priceHistory(offerId);
    }

    public Optional<Product> find(String id) {
        return find(id, null);
    }

    /** selectedVariantId=null chọn cấu hình đầu tiên; ID cấu hình không thuộc sản phẩm thì báo 404. */
    public Optional<Product> find(String id, String selectedVariantId) {
        return catalog.product(id).map(row -> assemble(row, selectedVariantId));
    }

    public Product product(String id, String selectedVariantId) {
        return find(id, selectedVariantId).orElseThrow(ApiException::missing);
    }

    private Product assemble(ProductRow row, String selectedVariantId) {
        List<Variant> variants = catalog.variants(row.id());
        Variant selected = selectedVariantId == null
                ? variants.stream().findFirst().orElse(null)
                : variants.stream()
                        .filter(v -> v.id().equals(selectedVariantId))
                        .findFirst()
                        .orElseThrow(ApiException::missing);
        return new Product(
                row.id(),
                row.name(),
                row.brand(),
                row.categoryId(),
                row.categoryName(),
                row.description(),
                row.imageUrl(),
                variants,
                selected == null ? null : selected.id(),
                selected == null ? "Chưa có cấu hình" : selected.name(),
                selected == null
                        ? List.of()
                        : selected.specs().entrySet().stream()
                                .map(e -> e.getKey() + ": " + e.getValue())
                                .toList(),
                selected == null ? List.of() : offers(selected.id()));
    }

    public List<Product> products() {
        return catalog.activeProductIds().stream()
                .map(id -> find(id).orElseThrow())
                .toList();
    }

    public List<Product> featured(int limit) {
        if (limit <= 0) return List.of();
        return catalog.activeProductIds(limit).stream()
                .map(id -> find(id).orElseThrow())
                .toList();
    }

    /** Sản phẩm cùng danh mục, trừ chính nó. */
    public List<Product> related(Product product, int limit) {
        if (limit <= 0) return List.of();
        return catalog.activeProductIdsByCategory(product.id(), product.categoryId(), limit).stream()
                .map(id -> find(id).orElseThrow())
                .toList();
    }

    /** Tìm không phân biệt dấu và thứ tự từ, lọc danh mục/còn hàng, sắp theo giá chào bán tốt nhất. */
    public List<Product> search(String query, String category, String sort, boolean inStock) {
        if (!SORTS.contains(sort)) throw ApiException.invalid("Kiểu sắp xếp không hợp lệ.");
        Comparator<Product> order = Comparator.comparing(Product::id);
        if (sort.startsWith("price-"))
            order = Comparator.comparing(
                    p -> p.bestOffer().price(),
                    Comparator.nullsLast(
                            sort.equals("price-desc")
                                    ? Comparator.<BigDecimal>reverseOrder()
                                    : Comparator.<BigDecimal>naturalOrder()));
        String[] words = Formats.normalize(query).trim().split("\\s+");
        return products().stream()
                .filter(p -> category.isBlank() || p.categoryId().equals(category))
                .filter(p -> Arrays.stream(words)
                        .allMatch(Formats.normalize(
                                p.name() + " " + p.brand() + " " + p.categoryName() + " " + p.variants())::contains))
                .filter(p -> !inStock || p.bestOffer().available())
                .sorted(order)
                .toList();
    }

    public ProductPage page(String query, String category, String sort, boolean inStock, int page, int size) {
        if (page < 0 || size < 1 || size > 100 || query.length() > 200)
            throw ApiException.invalid("Phân trang hoặc từ khóa không hợp lệ.");
        var all = search(query, category, sort, inStock);
        int start = (int) Math.min((long) page * size, all.size());
        return new ProductPage(all.subList(start, Math.min(start + size, all.size())), page, size, all.size());
    }

    /** Link trang nhà cung cấp; chỉ chấp nhận https để không chuyển người dùng tới link lạ. */
    public URI sourceUrl(String offerId) {
        URI url = URI.create(offer(offerId, false).sourceUrl());
        if (!"https".equalsIgnoreCase(url.getScheme()) || url.getHost() == null || url.getUserInfo() != null)
            throw ApiException.invalid("Link nguồn không hợp lệ.");
        return url;
    }
}
