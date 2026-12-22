package vn.nhom05.smartstore.favorite.dto;

import java.util.List;

/**
 * Trạng thái yêu thích để vẽ nút: {@code count} sản phẩm đã lưu; {@code ids} gồm cả các mã cùng model với sản phẩm đã
 * lưu (mở cùng sản phẩm từ nhà bán khác vẫn thấy đã yêu thích).
 */
public record FavoriteIds(int count, List<String> ids) {}
