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
        // Món hết hàng, chưa có giá, nhà bán tạm ẩn hoặc tin đã rời catalog vẫn giữ trong giỏ (không xóa), xếp cuối và
        // không
        // tính vào tổng, như mục "sản phẩm không khả dụng" của sàn thương mại điện tử: nhà bán có hàng lại hoặc tin
        // xuất
        // hiện lại sau lần nạp dữ liệu thì món tự mua được lại; khách tự xóa nếu không cần nữa.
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
