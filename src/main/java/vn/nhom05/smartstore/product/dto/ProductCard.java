package vn.nhom05.smartstore.product.dto;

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
        String configuration,
        int variantCount,
        String topCategoryId,
        String topCategoryName) {}
