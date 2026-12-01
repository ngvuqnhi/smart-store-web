package vn.nhom05.smartstore.product.dto;

/**
 * Thẻ sản phẩm ở trang danh sách: đủ để hiển thị và thêm vào giỏ, không kèm mô tả/thông số. topCategoryId/Name: danh mục
 * lớn chứa danh mục của sản phẩm (Laptop và Máy tính để bàn cùng thuộc Máy tính), dùng cho so sánh cùng danh mục.
 */
public record ProductCard(
        String id,
        String name,
        String brand,
        String categoryId,
        String categoryName,
        String icon,
        String imageUrl,
        int retailerCount,
        Offer bestOffer,
        String topCategoryId,
        String topCategoryName) {}
