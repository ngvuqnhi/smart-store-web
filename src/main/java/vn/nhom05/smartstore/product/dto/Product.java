package vn.nhom05.smartstore.product.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.Objects;

public record Product(
        String id,
        String name,
        String brand,
        String categoryId,
        String categoryName,
        String icon,
        String descriptionHtml,
        List<String> images,
        List<Spec> specs,
        String specsFrom,
        List<Offer> offers,
        List<ProductVariant> variants,
        String topCategoryId,
        String topCategoryName) {
    @JsonProperty
    public Offer bestOffer() {
        return offers.stream().min(Offer.BEST).orElse(Offer.none(id));
    }

    /** Số nhà bán khác nhau: một nhà bán có cả máy mới và máy trưng bày vẫn là một nơi bán. */
    @JsonProperty
    public int retailerCount() {
        return (int) offers.stream()
                .map(o -> Objects.toString(o.supplierId(), o.supplierName()))
                .distinct()
                .count();
    }

    @JsonProperty
    public Offer ownOffer() {
        return offers.stream()
                .filter(o -> id.equals(o.productId()))
                .min(Offer.BEST)
                .orElseGet(this::bestOffer);
    }
}
