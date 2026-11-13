package vn.nhom05.smartstore.cart.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.nhom05.smartstore.cart.dto.Cart;
import vn.nhom05.smartstore.cart.dto.CartItem;
import vn.nhom05.smartstore.cart.repository.CartRepository;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.product.service.CatalogService;

/** Giỏ nhu cầu mua sắm: số lượng là nhu cầu của khách, không phải tồn kho của nhà cung cấp. */
@Service
public class CartService {
    private final CartRepository carts;
    private final CatalogService catalog;

    public CartService(CartRepository carts, CatalogService catalog) {
        this.carts = carts;
        this.catalog = catalog;
    }

    public Cart get(UUID userId) {
        List<CartItem> items = carts.lines(userId).stream()
                .map(line -> {
                    // Giá luôn lấy theo chào bán hiện tại, kể cả khi chào bán đã ngừng hiển thị.
                    var offer = catalog.offer(line.offerId(), true);
                    return new CartItem(
                            offer.id(),
                            offer.productId(),
                            line.productName(),
                            line.variantName(),
                            offer,
                            line.quantity(),
                            offer.price() == null ? null : offer.price().multiply(BigDecimal.valueOf(line.quantity())));
                })
                .toList();
        return new Cart(
                items,
                items.stream().mapToInt(CartItem::quantity).sum(),
                items.stream()
                        .map(CartItem::subtotal)
                        .filter(Objects::nonNull)
                        .reduce(BigDecimal.ZERO, BigDecimal::add),
                items.stream().allMatch(i -> i.subtotal() != null));
    }

    @Transactional
    public Cart setQuantity(UUID userId, String offerId, int quantity) {
        var offer = catalog.offer(offerId, true);
        if (!offer.available()) throw ApiException.conflict("Chào bán chưa có giá hoặc không xác nhận còn hàng.");
        UUID cartId = carts.lockCart(userId);
        carts.saveQuantity(cartId, offerId, quantity);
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
