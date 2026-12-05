package vn.nhom05.smartstore.product.dto;

import java.util.List;
import java.util.Optional;

public record ComparisonRow(ProductCard product, List<Offer> offers) {
    public Optional<Offer> offerFor(String supplierId) {
        return offers.stream().filter(o -> o.supplierId().equals(supplierId)).min(Offer.BEST);
    }

    public boolean isBest(Offer offer) {
        return offer != null
                && offer.available()
                && offer.id().equals(product.bestOffer().id());
    }
}
