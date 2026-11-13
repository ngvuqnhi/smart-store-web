package vn.nhom05.smartstore.product.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Sản phẩm kèm cấu hình đang chọn và các chào bán của cấu hình đó. */
public record Product(
        String id,
        String name,
        String brand,
        String categoryId,
        String categoryName,
        String description,
        String imageUrl,
        List<Variant> variants,
        UUID selectedVariantId,
        String variantName,
        List<String> specs,
        List<Offer> offers) {
    public String icon() {
        return categoryId;
    }

    /** Chào bán rẻ nhất còn mua được; nếu không có thì rẻ nhất bất kỳ; không có chào bán nào thì một dòng trống. */
    @JsonProperty
    public Offer bestOffer() {
        return offers.stream()
                .filter(Offer::available)
                .min(Comparator.comparing(Offer::price))
                .orElseGet(() -> offers.stream()
                        .min(Comparator.comparing(Offer::price, Comparator.nullsLast(Comparator.naturalOrder())))
                        .orElse(new Offer(
                                null, null, id, "", "Chưa có chào bán", null, null, "UNKNOWN", null, null, false)));
    }

    public Optional<Offer> offerFor(String supplier) {
        return offers.stream().filter(o -> o.supplierId().equals(supplier)).findFirst();
    }
}
