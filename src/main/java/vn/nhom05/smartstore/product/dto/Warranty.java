package vn.nhom05.smartstore.product.dto;

import java.util.List;

public record Warranty(String offerId, String supplierName, String productId, boolean current, List<String> lines) {}
