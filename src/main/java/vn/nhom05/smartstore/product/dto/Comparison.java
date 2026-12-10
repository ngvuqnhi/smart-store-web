package vn.nhom05.smartstore.product.dto;

import java.util.List;

public record Comparison(
        List<Column> products, List<Row> rows, List<String> missing, boolean truncated, boolean mixedCategories) {
    public static final int MAX_PRODUCTS = 3;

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

    public record Row(String group, String name, List<String> values, boolean differs) {}
}
