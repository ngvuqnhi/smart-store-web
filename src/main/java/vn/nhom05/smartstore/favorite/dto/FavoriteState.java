package vn.nhom05.smartstore.favorite.dto;

/** Trạng thái sau khi lưu hoặc bỏ yêu thích: favorite là sản phẩm này còn trong danh sách không, count là tổng số mục. */
public record FavoriteState(String productId, boolean favorite, int count) {}
