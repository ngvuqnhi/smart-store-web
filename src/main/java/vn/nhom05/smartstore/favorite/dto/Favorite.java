package vn.nhom05.smartstore.favorite.dto;

import java.time.Instant;
import vn.nhom05.smartstore.product.dto.ProductCard;

public record Favorite(String productId, String name, Instant addedAt, ProductCard product) {}
