package vn.nhom05.smartstore.product.dto;

import java.math.BigDecimal;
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
    private static final Set<String> BUYABLE = Set.of("IN_STOCK", "LOW_STOCK");

    /** Chỉ mua được khi có giá và nguồn xác nhận còn hàng; UNKNOWN không tính là còn. */
    public boolean available() {
        return active && price != null && BUYABLE.contains(availability);
    }

    public String formattedPrice() {
        return Formats.money(price);
    }

    public String stockLabel() {
        return !active
                ? "Ngừng hiển thị"
                : switch (availability) {
                    case "IN_STOCK" -> "Còn hàng";
                    case "LOW_STOCK" -> "Sắp hết hàng";
                    case "OUT_OF_STOCK" -> "Hết hàng";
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
