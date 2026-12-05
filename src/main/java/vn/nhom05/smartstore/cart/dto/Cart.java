package vn.nhom05.smartstore.cart.dto;

import java.math.BigDecimal;
import java.util.List;

public record Cart(List<CartItem> items, int quantity, BigDecimal total, boolean completeTotal, int unavailableItems) {}
