package vn.nhom05.smartstore.cart.dto;

import java.math.BigDecimal;
import vn.nhom05.smartstore.product.dto.Offer;

public record CartItem(
        String offerId,
        String productId,
        String productName,
        Offer offer,
        int quantity,
        BigDecimal subtotal,
        boolean available) {}
