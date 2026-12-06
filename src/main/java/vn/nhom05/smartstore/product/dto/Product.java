package vn.nhom05.smartstore.product.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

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

    @JsonProperty
    public Offer ownOffer() {
        return offers.stream()
                .filter(o -> id.equals(o.productId()))
                .min(Offer.BEST)
                .orElseGet(this::bestOffer);
    }
}
