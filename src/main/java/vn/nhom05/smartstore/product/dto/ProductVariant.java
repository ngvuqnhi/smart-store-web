package vn.nhom05.smartstore.product.dto;

public record ProductVariant(String productId, String label, int retailerCount, Offer bestOffer, boolean selected) {}
