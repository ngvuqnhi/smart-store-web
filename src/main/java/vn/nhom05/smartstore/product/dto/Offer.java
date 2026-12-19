package vn.nhom05.smartstore.product.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import vn.nhom05.smartstore.common.Formats;

public record Offer(
        String id,
        String productId,
        String supplierId,
        String supplierName,
        BigDecimal price,
        BigDecimal originalPrice,
        String availability,
        String sourceUrl,
        String crawledAt,
        boolean active,
        boolean displayUnit) {
    public static final Comparator<Offer> CHEAPEST = Comparator.comparing(
                    Offer::price, Comparator.nullsLast(Comparator.<BigDecimal>naturalOrder()))
            .thenComparingLong(Offer::listingOrder);

    /**
     * Máy trưng bày: tên có "Demo" (Phong Vũ) hoặc "Hàng trưng bày" (Phúc Anh). URL "-demo--s…", "-hang-trung-bay--s…"
     * do SQL kiểm tra (CatalogRepository.DISPLAY_URL).
     */
    private static final Pattern DISPLAY_UNIT_NAME = Pattern.compile("\\b(demo|trung bay)\\b");

    public static boolean isDisplayUnitName(String productName) {
        return productName != null
                && DISPLAY_UNIT_NAME.matcher(Formats.normalize(productName)).find();
    }

    /** Có giá trước; trong số đó máy mới luôn đứng trước máy trưng bày, dù máy trưng bày rẻ hơn. */
    public static final Comparator<Offer> BEST = Comparator.comparing(Offer::available)
            .reversed()
            .thenComparing(Offer::displayUnit)
            .thenComparing(CHEAPEST);

    /**
     * Mỗi nhà bán một dòng, xếp từ rẻ đến đắt: tin có giá trước tin chưa có giá, rồi đúng sản phẩm đang xem (như đúng
     * màu), rồi chào bán tốt nhất. Máy mới và máy trưng bày của cùng nhà bán là hai dòng riêng để người mua thấy cả hai
     * giá.
     */
    public static List<Offer> onePerRetailer(List<Offer> offers, String ownProductId) {
        Map<String, Offer> chosen = new LinkedHashMap<>();
        for (Offer offer : offers)
            chosen.merge(
                    Objects.toString(offer.supplierId(), offer.supplierName()) + (offer.displayUnit() ? "|demo" : ""),
                    offer,
                    (a, b) -> {
                        if (a.available() != b.available()) return a.available() ? a : b;
                        boolean ownA = a.productId().equals(ownProductId);
                        if (ownA != b.productId().equals(ownProductId)) return ownA ? a : b;
                        return BEST.compare(a, b) <= 0 ? a : b;
                    });
        return chosen.values().stream().sorted(CHEAPEST).toList();
    }

    private static long listingOrder(Offer offer) {
        return offer.id() != null && offer.id().matches("\\d{1,18}") ? Long.parseLong(offer.id()) : Long.MAX_VALUE;
    }

    /**
     * Mua được: nhà bán đang hiển thị và tin có giá. Không xét tồn kho vì dữ liệu tồn kho của các nhà bán không đồng đều
     * (có nhà bán không ghi, có nhà bán luôn ghi 0).
     */
    public boolean available() {
        return active && price != null;
    }

    public String formattedPrice() {
        return Formats.money(price);
    }

    private static final DateTimeFormatter CRAWLED =
            DateTimeFormatter.ofPattern("HH:mm · dd/MM/yyyy").withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

    public String crawledLabel() {
        if (crawledAt == null) return null;
        try {
            return CRAWLED.format(Instant.parse(crawledAt));
        } catch (java.time.format.DateTimeParseException ignored) {
            return null;
        }
    }

    @JsonProperty
    public DataFreshness freshness() {
        return DataFreshness.at(crawledAt, Instant.now());
    }

    public static Offer none(String productId) {
        return new Offer(null, productId, "", "Chưa có chào bán", null, null, "UNKNOWN", null, null, false, false);
    }
}
