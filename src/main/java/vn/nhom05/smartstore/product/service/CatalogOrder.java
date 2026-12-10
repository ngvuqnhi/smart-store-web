package vn.nhom05.smartstore.product.service;

import java.util.Comparator;
import java.util.Set;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.product.service.CatalogIndex.Entry;

/** Các kiểu sắp xếp danh sách sản phẩm. */
final class CatalogOrder {
    static final String FEATURED_SORT = "featured";
    static final String PRICE_ASC = "price-asc";
    static final String PRICE_DESC = "price-desc";
    private static final Set<String> SORTS = Set.of(FEATURED_SORT, PRICE_ASC, PRICE_DESC);

    /** Nổi bật: nhiều nhà bán, còn hàng, có ảnh, mới cập nhật lên trước. */
    static final Comparator<Entry> FEATURED = Comparator.comparingInt(Entry::retailerCount)
            .reversed()
            .thenComparing(Entry::inStock, Comparator.reverseOrder())
            .thenComparing(e -> e.imageUrl() != null, Comparator.reverseOrder())
            .thenComparing(Entry::observedAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparingLong(Entry::key);

    private CatalogOrder() {}

    static void check(String sort) {
        if (!SORTS.contains(sort)) throw ApiException.invalid("Kiểu sắp xếp không hợp lệ.");
    }

    /** Thứ tự theo giá hiển thị của sản phẩm; giá trống xếp cuối, cùng giá thì theo nổi bật. */
    static Comparator<Entry> of(String sort) {
        return switch (sort) {
            case PRICE_ASC -> Comparator.comparing(Entry::shownPrice, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(FEATURED);
            case PRICE_DESC -> Comparator.comparing(Entry::shownPrice, Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(FEATURED);
            default -> FEATURED;
        };
    }
}
