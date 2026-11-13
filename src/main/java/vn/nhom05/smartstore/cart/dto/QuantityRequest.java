package vn.nhom05.smartstore.cart.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Số lượng nguyên 1–99; số lẻ như 1.5 bị Jackson từ chối (accept-float-as-int: false). */
public record QuantityRequest(@NotNull @Min(1) @Max(99) Integer quantity) {}
