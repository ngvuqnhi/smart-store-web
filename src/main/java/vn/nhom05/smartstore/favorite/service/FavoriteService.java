package vn.nhom05.smartstore.favorite.service;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.favorite.dto.Favorite;
import vn.nhom05.smartstore.favorite.dto.FavoriteState;
import vn.nhom05.smartstore.favorite.repository.FavoriteRepository;
import vn.nhom05.smartstore.product.dto.ProductCard;
import vn.nhom05.smartstore.product.service.CatalogService;

/** Sản phẩm yêu thích của khách hàng: lưu, bỏ, xem lại; giá và tình trạng luôn lấy theo catalog hiện tại. */
@Service
public class FavoriteService {
    static final int MAX_FAVORITES = 500;

    private final FavoriteRepository favorites;
    private final CatalogService catalog;

    public FavoriteService(FavoriteRepository favorites, CatalogService catalog) {
        this.favorites = favorites;
        this.catalog = catalog;
    }

    public List<Favorite> list(UUID userId) {
        var rows = favorites.list(userId);
        Map<String, ProductCard> cards = catalog.cardsOf(
                rows.stream().map(FavoriteRepository.Row::productId).toList());
        return rows.stream()
                .map(row -> {
                    ProductCard card = cards.get(row.productId());
                    String name = card != null
                            ? card.name()
                            : row.productName() != null ? row.productName() : "Sản phẩm không còn trên catalog";
                    return new Favorite(row.productId(), name, row.addedAt(), card);
                })
                .toList();
    }

    public List<String> ids(UUID userId) {
        return favorites.ids(userId);
    }

    /** Lưu lại sản phẩm đã có thì không lỗi (bấm hai lần không tạo hai dòng). Sản phẩm không có trong catalog trả 404. */
    public FavoriteState add(UUID userId, String productId) {
        if (!catalog.productExists(productId)) throw ApiException.missing();
        if (!favorites.ids(userId).contains(productId) && favorites.count(userId) >= MAX_FAVORITES)
            throw ApiException.conflict("Danh sách yêu thích tối đa " + MAX_FAVORITES + " sản phẩm. Hãy bỏ bớt trước.");
        favorites.add(userId, productId);
        return new FavoriteState(productId, true, favorites.count(userId));
    }

    /** Bỏ được cả sản phẩm đã rời catalog. */
    public FavoriteState remove(UUID userId, String productId) {
        favorites.remove(userId, productId);
        return new FavoriteState(productId, false, favorites.count(userId));
    }
}
