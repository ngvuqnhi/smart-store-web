package vn.nhom05.smartstore.product.dto;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** Một dòng của bảng so sánh: sản phẩm có từ hai nhà bán trở lên và chào bán của từng nhà. */
public record ComparisonRow(ProductCard product, List<Offer> offers) {
    /** Chào bán rẻ nhất (còn mua được) của nhà bán này, nếu có. */
    public Optional<Offer> offerFor(String supplierId) {
        return offers.stream()
                .filter(o -> o.supplierId().equals(supplierId))
                .min(Comparator.comparing(Offer::available)
                        .reversed()
                        .thenComparing(Offer::price, Comparator.nullsLast(Comparator.naturalOrder())));
    }

    public boolean isBest(Offer offer) {
        return offer != null
                && offer.available()
                && offer.id().equals(product.bestOffer().id());
    }
}
