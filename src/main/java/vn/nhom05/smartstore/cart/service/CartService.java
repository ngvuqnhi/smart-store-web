package vn.nhom05.smartstore.cart.service;

import java.math.BigDecimal;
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
        var lines = carts.lines(userId);
        // Giá luôn lấy theo chào bán hiện tại (một truy vấn cho cả giỏ), kể cả khi chào bán đã ngừng hiển thị.
        Map<String, Offer> offers =
                catalog.offers(lines.stream().map(CartRepository.Line::offerId).toList());
        // Listing đã bị pipeline xóa hẳn (nạp lại với mã mới) thì không còn gì để hiển thị hay mua: bỏ khỏi giỏ, báo số
        // món
        // để giao diện thông báo, thay vì để món biến mất không lời giải thích và nằm mãi trong database.
        List<String> gone = lines.stream()
                .map(CartRepository.Line::offerId)
                .filter(id -> !offers.containsKey(id))
                .toList();
        if (!gone.isEmpty()) carts.removeItems(userId, gone);
        List<CartItem> items = lines.stream()
                .filter(line -> offers.containsKey(line.offerId()))
                .map(line -> {
                    var offer = offers.get(line.offerId());
                    return new CartItem(
                            offer.id(),
                            offer.productId(),
                            line.productName(),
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
                items.stream().allMatch(i -> i.subtotal() != null),
                gone.size());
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
