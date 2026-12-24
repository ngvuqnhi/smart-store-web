package vn.nhom05.smartstore.product.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class ComparisonRowTest {
    @Test
    void everyRetailerAtTheBestPriceIsHighlighted() {
        Offer phongVu = offer("1", "15690000", false);
        Offer phucAnh = offer("2", "15690000", false);
        Offer cellphones = offer("3", "17990000", false);
        ComparisonRow row = row(phongVu, phucAnh, cellphones);
        assertThat(row.isBest(phongVu)).isTrue();
        assertThat(row.isBest(phucAnh)).isTrue();
        assertThat(row.isBest(cellphones)).isFalse();
        assertThat(row.isBest(null)).isFalse();
    }

    @Test
    void aDisplayUnitAtTheBestPriceIsNotHighlighted() {
        Offer fresh = offer("1", "15690000", false);
        Offer display = offer("2", "15690000", true);
        ComparisonRow row = row(fresh, display);
        assertThat(row.isBest(fresh)).isTrue();
        assertThat(row.isBest(display)).isFalse();
    }

    @Test
    void offersWithoutPriceAreNeverHighlighted() {
        Offer noPrice = offer("1", null, false);
        ComparisonRow row = row(noPrice, offer("2", null, false));
        assertThat(row.isBest(noPrice)).isFalse();
    }

    private static ComparisonRow row(Offer... offers) {
        Offer best = List.of(offers).stream().min(Offer.BEST).orElseThrow();
        ProductCard card = new ProductCard(
                "10", "Laptop", "Acer", "2", "Laptop", null, null, offers.length, best, null, 1, "1", "Laptop");
        return new ComparisonRow(card, List.of(offers));
    }

    private static Offer offer(String id, String price, boolean displayUnit) {
        return new Offer(
                id,
                id,
                id,
                "Nhà bán " + id,
                price == null ? null : new BigDecimal(price),
                null,
                "UNKNOWN",
                "https://example.com/" + id,
                "2026-12-01T00:00:00Z",
                true,
                displayUnit);
    }
}
