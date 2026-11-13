package vn.nhom05.smartstore.cart.dto;

import java.math.BigDecimal;
import java.util.UUID;
import vn.nhom05.smartstore.product.dto.Offer;

/** subtotal là null khi chào bán chưa có giá. */
public record CartItem(
        UUID offerId,
        String productId,
        String productName,
        String variantName,
        Offer offer,
        int quantity,
        BigDecimal subtotal) {}
