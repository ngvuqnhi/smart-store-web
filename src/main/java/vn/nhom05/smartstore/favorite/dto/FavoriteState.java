package vn.nhom05.smartstore.favorite.dto;

import java.util.List;

/** {@code sameModel}: mọi mã cùng model với sản phẩm vừa lưu/bỏ, để nút yêu thích của các mã đó đổi theo. */
public record FavoriteState(String productId, boolean favorite, int count, List<String> sameModel) {}
