package vn.nhom05.smartstore.product.dto;

/** Thẻ sản phẩm ở trang danh sách: đủ để hiển thị và thêm vào giỏ, không kèm mô tả/thông số. */
public record ProductCard(
        String id,
        String name,
        String brand,
        String categoryId,
        String categoryName,
        String icon,
        String imageUrl,
        int retailerCount,
        Offer bestOffer) {}
