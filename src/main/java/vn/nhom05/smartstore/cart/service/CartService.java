package vn.nhom05.smartstore.cart.service;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.nhom05.smartstore.cart.dto.Cart;
import vn.nhom05.smartstore.cart.dto.CartItem;
import vn.nhom05.smartstore.cart.repository.CartRepository;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.product.dto.Offer;
import vn.nhom05.smartstore.product.service.CatalogService;

@Service
public class CartService {
    private final CartRepository carts;
    private final CatalogService catalog;

    public CartService(CartRepository carts, CatalogService catalog) {
        this.carts = carts;
        this.catalog = catalog;
    }

    public Cart get(UUID userId) {
        var lines = carts.lines(userId);
        Map<String, Offer> offers =
                catalog.offers(lines.stream().map(CartRepository.Line::offerId).toList());
        List<CartItem> items = lines.stream()
                .map(line -> {
                    Offer offer = offers.get(line.offerId());
                    boolean available = offer != null && offer.available();
                    return new CartItem(
                            line.offerId(),
                            offer == null ? null : offer.productId(),
                            line.productName(),
                            offer,
                            line.quantity(),
                            available ? offer.price().multiply(BigDecimal.valueOf(line.quantity())) : null,
                            available);
                })
                .sorted(Comparator.comparing(CartItem::available).reversed())
                .toList();
        int unavailable = (int) items.stream().filter(i -> !i.available()).count();
        return new Cart(
                items,
                items.stream().mapToInt(CartItem::quantity).sum(),
                items.stream()
                        .map(CartItem::subtotal)
                        .filter(Objects::nonNull)
                        .reduce(BigDecimal.ZERO, BigDecimal::add),
                unavailable == 0,
                unavailable);
    }

    @Transactional
    public Cart setQuantity(UUID userId, String offerId, int quantity) {
        var offer = catalog.offer(offerId, true);
        if (!offer.available()) throw ApiException.conflict("Chào bán chưa có giá hoặc không xác nhận còn hàng.");
        UUID cartId = carts.lockCart(userId);
        carts.saveQuantity(cartId, offer.id(), quantity);
        carts.touch(userId);
        return get(userId);
    }

    @Transactional
    public Cart remove(UUID userId, String offerId) {
        carts.removeItem(userId, offerId);
        carts.touch(userId);
        return get(userId);
    }
}
