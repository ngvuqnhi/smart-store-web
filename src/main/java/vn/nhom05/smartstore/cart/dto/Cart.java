package vn.nhom05.smartstore.cart.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * completeTotal=false khi có món chưa có giá, nên tổng tiền chưa đầy đủ. removedItems: số món vừa được bỏ khỏi giỏ vì
 * listing không còn trong catalog (pipeline nạp lại), để giao diện báo cho khách một lần.
 */
public record Cart(List<CartItem> items, int quantity, BigDecimal total, boolean completeTotal, int removedItems) {}
