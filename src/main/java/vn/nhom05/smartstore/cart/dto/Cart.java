package vn.nhom05.smartstore.cart.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * items: các món mua được trước, các món không khả dụng (hết hàng, chưa có giá, nhà bán tạm ẩn, tin đã rời catalog) xếp
 * cuối. quantity: tổng số lượng của mọi món. total chỉ cộng các món mua được; completeTotal=false khi có món không khả
 * dụng chưa được tính. unavailableItems: số món không khả dụng.
 */
public record Cart(List<CartItem> items, int quantity, BigDecimal total, boolean completeTotal, int unavailableItems) {}
