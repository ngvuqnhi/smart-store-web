package vn.nhom05.smartstore.product.dto;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;
import vn.nhom05.smartstore.common.Formats;

/** Chào bán của một nhà cung cấp cho một cấu hình. active = offer và mọi thứ nó thuộc về đều đang hiển thị. */
public record Offer(
        UUID id,
        UUID variantId,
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
}
