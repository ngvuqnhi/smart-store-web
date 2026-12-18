package vn.nhom05.smartstore.product.service;

import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import vn.nhom05.smartstore.product.dto.Category;
import vn.nhom05.smartstore.product.dto.Offer;
import vn.nhom05.smartstore.product.dto.Product;
import vn.nhom05.smartstore.product.dto.Spec;
import vn.nhom05.smartstore.product.dto.Warranty;
import vn.nhom05.smartstore.product.repository.CatalogRepository;
import vn.nhom05.smartstore.product.repository.CatalogRepository.ProductRow;
import vn.nhom05.smartstore.product.repository.CatalogRepository.SpecRow;
import vn.nhom05.smartstore.product.service.CatalogIndex.Snapshot;

/** Trang chi tiết sản phẩm: chào bán của cả model, thông số, mô tả, ảnh, phiên bản và bảo hành theo nhà bán. */
@Component
class ProductDetails {
    private static final List<String> WARRANTY_SPECS =
            List.of("warranty_information", "Bảo hành", "Bảo hành chi tiết", "Thời gian bảo hành");
    private static final Pattern WARRANTY_TERM = Pattern.compile("(?iu)\\d+\\s*(ngày|tháng|năm)\\b.*");
    private static final int MAX_WARRANTY_LINES = 6;

    private final CatalogRepository catalog;
    private final CatalogIndex index;
    private final ProductVariants variants;

    ProductDetails(CatalogRepository catalog, CatalogIndex index, ProductVariants variants) {
        this.catalog = catalog;
        this.index = index;
        this.variants = variants;
    }

    /** Sản phẩm theo mã; sản phẩm không còn nơi bán mà có sản phẩm mới cùng link thì trả sản phẩm mới. */
    Optional<Product> find(String id) {
        Long key = CatalogRepository.key(id);
        if (key == null) return Optional.empty();
        return catalog.product(index.get().resolve(key)).map(this::product);
    }

    private Product product(ProductRow row) {
        Snapshot s = index.get();
        Category category = s.category(row.categoryKey());
        Category top = s.topCategory(row.categoryKey());
        String viewed = Long.toString(row.key());
        List<Offer> offers = Offer.onePerRetailer(
                catalog.offersOfProducts(s.sameModel(row.key())).stream()
                        .filter(Offer::active)
                        .filter(s::current)
                        .toList(),
                viewed);
        List<SpecRow> specRows = catalog.specs(row.key());
        List<Spec> specs = ProductContent.specs(specRows);
        // Nhà bán này không ghi thông số thì mượn của nhà bán khác bán cùng model, có ghi nguồn.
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
        return new Product(
                viewed,
                row.name(),
                row.brand(),
                category.id(),
                category.name(),
                category.icon(),
                description,
                images(s, row),
                specs,
                specsFrom,
                offers,
                variants.of(row.key()),
                top.id(),
                top.name());
    }

    /** Ảnh của chính sản phẩm (bỏ ảnh chung của website); không có thì dùng ảnh của sản phẩm cùng model. */
    private List<String> images(Snapshot s, ProductRow row) {
        List<String> own = ProductContent.images(row.imageUrl(), catalog.listingImages(row.key())).stream()
                .filter(url -> !s.siteImages().contains(url))
                .toList();
        return own.isEmpty() ? ProductContent.images(s.imageOfModel(row.key()), List.of()) : own;
    }

    /** Bảo hành ghi trong thông số của từng nhà bán; nhà bán của sản phẩm đang xem đứng đầu. */
    List<Warranty> warranties(Product product) {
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
}
