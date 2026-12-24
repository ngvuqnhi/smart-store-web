package vn.nhom05.smartstore.product.dto;

import java.util.List;
import java.util.Optional;

public record ComparisonRow(ProductCard product, List<Offer> offers) {
    public Optional<Offer> offerFor(String supplierId) {
        return offers.stream().filter(o -> o.supplierId().equals(supplierId)).min(Offer.BEST);
    }

    /** Ô được tô khi bằng giá tốt nhất: hai nhà bán cùng giá thì tô cả hai, máy trưng bày không tô cạnh máy mới. */
    public boolean isBest(Offer offer) {
        Offer best = product.bestOffer();
        return offer != null
                && offer.available()
                && best.available()
                && offer.displayUnit() == best.displayUnit()
                && offer.price().compareTo(best.price()) == 0;
    }
}
