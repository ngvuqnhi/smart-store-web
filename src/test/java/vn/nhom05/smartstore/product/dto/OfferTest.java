package vn.nhom05.smartstore.product.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class OfferTest {
    @Test
    void displayUnitsAreRecognisedFromTheProductName() {
        assertThat(Offer.isDisplayUnitName("Laptop MSI Cyborg 15 A13UC-861VN (i5-13420H) (Đen) - Demo"))
                .isTrue();
        assertThat(Offer.isDisplayUnitName("Laptop HP OmniBook 5 AI 16-AF1048TU (Hàng trưng bày) (Ultra 5 225U)"))
                .isTrue();
        assertThat(Offer.isDisplayUnitName("Điện thoại Panasonic KX-TGB110 - Đen ( Hàng trưng bầy )"))
                .isTrue();
        assertThat(Offer.isDisplayUnitName("Laptop MSI Cyborg 15 A13UC-861VN (i5-13420H) (Đen)"))
                .isFalse();
        assertThat(Offer.isDisplayUnitName("Bo mạch Demoboard X1")).isFalse();
        assertThat(Offer.isDisplayUnitName(null)).isFalse();
    }

    @Test
    void aNewUnitIsTheBestOfferEvenWhenADisplayUnitIsCheaper() {
        Offer fresh = offer("1", "20000000", "IN_STOCK", false);
        Offer display = offer("2", "15000000", "IN_STOCK", true);
        assertThat(Stream.of(display, fresh).min(Offer.BEST)).contains(fresh);
    }

    @Test
    void aBuyableDisplayUnitStillBeatsANewUnitThatCannotBeBought() {
        Offer soldOut = offer("1", "20000000", "OUT_OF_STOCK", false);
        Offer display = offer("2", "15000000", "IN_STOCK", true);
        assertThat(Stream.of(soldOut, display).min(Offer.BEST)).contains(display);
    }

    private static Offer offer(String id, String price, String availability, boolean displayUnit) {
        return new Offer(
                id,
                id,
                "16",
                "Phong Vũ",
                new BigDecimal(price),
                null,
                availability,
                "https://example.com/" + id,
                "2026-12-01T00:00:00Z",
                true,
                displayUnit);
    }
}
