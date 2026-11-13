package vn.nhom05.smartstore.product.dto;

import java.util.Map;

/** Một cấu hình của sản phẩm (ví dụ RAM 16GB / SSD 512GB). */
public record Variant(String id, String name, String variantKey, Map<String, Object> specs) {}
