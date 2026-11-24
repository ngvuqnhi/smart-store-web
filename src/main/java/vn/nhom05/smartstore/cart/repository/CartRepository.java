package vn.nhom05.smartstore.cart.repository;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Truy cập app.carts và app.cart_items (mỗi tài khoản một giỏ). listing_key là mã listing của catalog. */
@Repository
public class CartRepository {
    /** Một dòng giỏ kèm tên sản phẩm; giá và tình trạng lấy từ catalog. productName null nếu listing đã bị xóa. */
    public record Line(String offerId, int quantity, String productName) {}

    private final JdbcTemplate db;

    public CartRepository(JdbcTemplate db) {
        this.db = db;
    }

    public List<Line> lines(UUID userId) {
        // app lưu mã dạng chữ, catalog dùng bigint: đổi kiểu phía app để vẫn dùng được index của catalog.
        return db.query(
                """
                SELECT i.listing_key, i.quantity, p.product_name
                FROM app.cart_items i JOIN app.carts c ON c.id = i.cart_id
                LEFT JOIN public.product_listings l
                       ON l.listing_key = CASE WHEN i.listing_key ~ '^[0-9]{1,18}$' THEN i.listing_key::bigint END
                LEFT JOIN public.products p ON p.product_key = l.product_key
                WHERE c.user_id = ? ORDER BY i.added_at, i.listing_key
                """,
                (r, n) -> new Line(r.getString("listing_key"), r.getInt("quantity"), r.getString("product_name")),
                userId);
    }

    /** Tạo giỏ nếu chưa có rồi khóa dòng giỏ đến hết transaction, để hai lần thêm cùng lúc không ghi đè nhau. */
    public UUID lockCart(UUID userId) {
        db.update("INSERT INTO app.carts(user_id) VALUES (?) ON CONFLICT(user_id) DO NOTHING", userId);
        return db.queryForObject("SELECT id FROM app.carts WHERE user_id=? FOR UPDATE", UUID.class, userId);
    }

    public void saveQuantity(UUID cartId, String offerId, int quantity) {
        db.update(
                "INSERT INTO app.cart_items(cart_id,listing_key,quantity) VALUES (?,?,?) ON CONFLICT(cart_id,listing_key) DO UPDATE SET quantity=excluded.quantity",
                cartId,
                offerId,
                quantity);
    }

    public void removeItem(UUID userId, String offerId) {
        db.update(
                "DELETE FROM app.cart_items WHERE listing_key=? AND cart_id IN (SELECT id FROM app.carts WHERE user_id=?)",
                offerId,
                userId);
    }

    public void removeItems(UUID userId, List<String> offerIds) {
        for (String offerId : offerIds) removeItem(userId, offerId);
    }

    public void touch(UUID userId) {
        db.update("UPDATE app.carts SET updated_at=now() WHERE user_id=?", userId);
    }
}
