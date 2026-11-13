package vn.nhom05.smartstore.product.dto;

import java.math.BigDecimal;
import java.time.Instant;

/** Một lần ghi nhận giá của chào bán. */
public record PricePoint(Instant recordedAt, BigDecimal price, String availability) {}
