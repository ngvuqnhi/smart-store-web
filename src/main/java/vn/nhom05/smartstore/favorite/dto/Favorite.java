package vn.nhom05.smartstore.favorite.dto;

import java.time.Instant;
import vn.nhom05.smartstore.product.dto.ProductCard;

/**
 * Một sản phẩm trong danh sách yêu thích. product là thẻ sản phẩm hiện tại (giá tốt nhất, số nơi bán); null khi sản phẩm
 * đã rời catalog (pipeline nạp lại): mục vẫn được giữ để khách tự bỏ.
 */
public record Favorite(String productId, String name, Instant addedAt, ProductCard product) {}
