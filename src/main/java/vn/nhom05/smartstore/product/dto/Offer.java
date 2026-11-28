package vn.nhom05.smartstore.product.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.Set;
import vn.nhom05.smartstore.common.Formats;

/**
 * Chào bán của một nhà bán (một dòng product_listings và giá/tình trạng hiện tại).
 * active = listing, sản phẩm và nhà bán đều đang hiển thị.
 */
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
    /** Tình trạng mua được (sắp hết hàng vẫn là còn hàng); SQL lọc còn hàng, đề xuất dùng cùng danh sách này. */
    public static final Set<String> BUYABLE = Set.of("IN_STOCK", "LOW_STOCK");

    /** Rẻ trước (chưa có giá xếp cuối); cùng giá thì theo mã tin đăng để thứ tự luôn ổn định. */
    public static final Comparator<Offer> CHEAPEST = Comparator.comparing(
                    Offer::price, Comparator.nullsLast(Comparator.<BigDecimal>naturalOrder()))
            .thenComparingLong(Offer::listingOrder);

    /** Chào bán tốt nhất, dùng chung cho thẻ, trang chi tiết, bảng so sánh: mua được trước, rồi rẻ trước. */
    public static final Comparator<Offer> BEST =
            Comparator.comparing(Offer::available).reversed().thenComparing(CHEAPEST);

    private static long listingOrder(Offer offer) {
        return offer.id() != null && offer.id().matches("\\d{1,18}") ? Long.parseLong(offer.id()) : Long.MAX_VALUE;
    }

    /** Chỉ mua được khi có giá và nguồn xác nhận còn hàng; UNKNOWN không tính là còn. */
    public boolean available() {
        return active && price != null && BUYABLE.contains(availability);
    }

    public String formattedPrice() {
        return Formats.money(price);
    }

    private static final DateTimeFormatter CRAWLED =
            DateTimeFormatter.ofPattern("HH:mm · dd/MM/yyyy").withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

    /** Thời điểm giá được ghi nhận (observed_at), giờ Việt Nam, ví dụ "22:30 · 01/11/2026"; null nếu chưa có. */
    public String crawledLabel() {
        return crawledAt == null ? null : CRAWLED.format(Instant.parse(crawledAt));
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

    /** Dòng thay thế khi sản phẩm chưa có chào bán nào. */
    public static Offer none(String productId) {
        return new Offer(null, productId, "", "Chưa có chào bán", null, null, "UNKNOWN", null, null, false);
    }
}
