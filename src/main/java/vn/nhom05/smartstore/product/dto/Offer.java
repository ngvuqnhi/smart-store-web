package vn.nhom05.smartstore.product.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.Set;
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
        boolean active) {
    public static final Set<String> BUYABLE = Set.of("IN_STOCK", "LOW_STOCK");

    public static final Comparator<Offer> CHEAPEST = Comparator.comparing(
                    Offer::price, Comparator.nullsLast(Comparator.<BigDecimal>naturalOrder()))
            .thenComparingLong(Offer::listingOrder);

    public static final Comparator<Offer> BEST =
            Comparator.comparing(Offer::available).reversed().thenComparing(CHEAPEST);

    private static long listingOrder(Offer offer) {
        return offer.id() != null && offer.id().matches("\\d{1,18}") ? Long.parseLong(offer.id()) : Long.MAX_VALUE;
    }

    public boolean available() {
        return active && price != null && BUYABLE.contains(availability);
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

    public String stockLabel() {
        return !active
                ? "Ngừng hiển thị"
                : switch (availability) {
                    case "IN_STOCK" -> "Còn hàng";
                    case "LOW_STOCK" -> "Sắp hết hàng";
                    case "OUT_OF_STOCK" -> "Hết hàng";
                    case "PRE_ORDER" -> "Đặt trước";
                    default -> "Chưa rõ tình trạng";
                };
    }

    public String stockClass() {
        return available() ? "available" : "out";
    }

    public static Offer none(String productId) {
        return new Offer(null, productId, "", "Chưa có chào bán", null, null, "UNKNOWN", null, null, false);
    }
}
