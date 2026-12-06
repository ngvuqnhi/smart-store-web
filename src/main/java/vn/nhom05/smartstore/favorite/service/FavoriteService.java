package vn.nhom05.smartstore.favorite.service;

import java.math.BigDecimal;
import java.text.Collator;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.favorite.dto.Favorite;
import vn.nhom05.smartstore.favorite.dto.FavoriteState;
import vn.nhom05.smartstore.favorite.repository.FavoriteRepository;
import vn.nhom05.smartstore.product.dto.ProductCard;
import vn.nhom05.smartstore.product.service.CatalogService;

@Service
public class FavoriteService {
    static final int MAX_FAVORITES = 500;

    private static final Map<String, Comparator<Favorite>> SORTS = Map.of(
            "price-asc", Comparator.comparing(FavoriteService::price, Comparator.nullsLast(Comparator.naturalOrder())),
            "price-desc", Comparator.comparing(FavoriteService::price, Comparator.nullsLast(Comparator.reverseOrder())),
            "name", Comparator.comparing(Favorite::name, Collator.getInstance(Locale.forLanguageTag("vi"))));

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

    public List<Favorite> list(UUID userId, String sort) {
        Comparator<Favorite> order = SORTS.get(sort);
        List<Favorite> items = list(userId);
        return order == null ? items : items.stream().sorted(order).toList();
    }

    public List<String> ids(UUID userId) {
        return favorites.ids(userId);
    }

    @Transactional
    public FavoriteState add(UUID userId, String productId) {
        productId = catalog.canonicalProductId(productId);
        if (!catalog.productExists(productId)) throw ApiException.missing();
        favorites.lockUser(userId);
        if (!favorites.ids(userId).contains(productId) && favorites.count(userId) >= MAX_FAVORITES)
            throw ApiException.conflict("Danh sách yêu thích tối đa " + MAX_FAVORITES + " sản phẩm. Hãy bỏ bớt trước.");
        favorites.add(userId, productId);
        return new FavoriteState(productId, true, favorites.count(userId));
    }

    @Transactional
    public FavoriteState remove(UUID userId, String productId) {
        favorites.lockUser(userId);
        // Giữ khả năng xóa các mã cũ không còn tồn tại trong catalog.
        favorites.remove(userId, productId);
        if (productId.matches("\\d{1,18}")) {
            String canonical = catalog.canonicalProductId(productId);
            if (!canonical.equals(productId)) favorites.remove(userId, canonical);
            productId = canonical;
        }
        return new FavoriteState(productId, false, favorites.count(userId));
    }

    private static BigDecimal price(Favorite favorite) {
        return favorite.product() == null
                ? null
                : favorite.product().bestOffer().price();
    }
}
