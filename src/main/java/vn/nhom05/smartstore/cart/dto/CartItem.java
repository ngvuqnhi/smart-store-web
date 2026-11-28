package vn.nhom05.smartstore.cart.dto;

import java.math.BigDecimal;
import vn.nhom05.smartstore.product.dto.Offer;

/**
 * available: chào bán còn mua được (có giá, còn hàng hoặc sắp hết, nhà bán đang hiển thị). offer và productId là null khi
 * tin đăng đã rời catalog (pipeline nạp lại); món vẫn được giữ để khách tự xóa. subtotal chỉ có khi mua được.
 */
public record CartItem(
        String offerId,
        String productId,
        String productName,
        Offer offer,
        int quantity,
        BigDecimal subtotal,
        boolean available) {}
