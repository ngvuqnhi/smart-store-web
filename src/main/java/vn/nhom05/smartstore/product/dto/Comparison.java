package vn.nhom05.smartstore.product.dto;

import java.util.List;

/**
 * Bảng so sánh nhiều sản phẩm. products: các cột theo thứ tự chọn. rows: mỗi dòng một thông số, values cùng thứ tự với
 * products (null là sản phẩm không có thông số đó); differs = giá trị không giống nhau ở mọi sản phẩm. missing: mã không
 * còn trong catalog; truncated: có nhiều hơn số sản phẩm tối đa nên phần sau bị bỏ; mixedCategories: khác danh mục lớn.
 */
public record Comparison(
        List<Column> products, List<Row> rows, List<String> missing, boolean truncated, boolean mixedCategories) {
    /** specsFrom: nhà bán có thông số được mượn (cùng model) khi sản phẩm không có bảng thông số riêng. */
    public record Column(
            String id,
            String name,
            String brand,
            String categoryName,
            String topCategoryId,
            String topCategoryName,
            String icon,
            String imageUrl,
            int retailerCount,
            Offer bestOffer,
            String specsFrom) {}

    /**
     * group: "Cấu hình chính" (RAM/ổ cứng web đọc từ thông số hoặc tên), rồi các nhóm thông số như trang bán đồ điện tử
     * (Bộ xử lý, RAM, Lưu trữ, Màn hình, Đồ họa, Pin và sạc, Kết nối và cổng, ...), cuối cùng "Thông tin khác".
     */
    public record Row(String group, String name, List<String> values, boolean differs) {}
}
