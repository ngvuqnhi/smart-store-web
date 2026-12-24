package vn.nhom05.smartstore.product.dto;

import java.util.List;

/**
 * Sản phẩm trong bảng gợi ý của trợ lý AI, đọc từ catalog của web: thẻ sản phẩm (tên, ảnh, số nơi bán, giá tốt nhất
 * như trang chi tiết) và cấu hình chính đọc từ thông số (CPU, RAM, lưu trữ, màn hình).
 */
public record ProductBrief(ProductCard card, List<String> specs) {
    public ProductBrief {
        specs = specs == null ? List.of() : List.copyOf(specs);
    }
}
