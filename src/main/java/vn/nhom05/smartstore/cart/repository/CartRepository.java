package vn.nhom05.smartstore.cart.repository;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Truy cập app.carts và app.cart_items (mỗi tài khoản một giỏ). */
@Repository
public class CartRepository {
    /** Một dòng giỏ kèm tên để hiển thị; giá và tình trạng lấy từ catalog. */
    public record Line(UUID offerId, int quantity, String productName, String variantName) {}

    private final JdbcTemplate db;

    public CartRepository(JdbcTemplate db) {
        this.db = db;
    }

    public List<Line> lines(UUID userId) {
        return db.query(
                """
                SELECT i.offer_id,i.quantity,p.name AS product_name,v.name AS variant_name
                FROM app.cart_items i JOIN app.carts c ON c.id=i.cart_id
                JOIN serving.offers o ON o.id=i.offer_id JOIN serving.product_variants v ON v.id=o.variant_id
                JOIN serving.products p ON p.id=v.product_id
                WHERE c.user_id=? ORDER BY i.added_at,i.offer_id
                """,
                (r, n) -> new Line(
                        r.getObject("offer_id", UUID.class),
                        r.getInt("quantity"),
                        r.getString("product_name"),
                        r.getString("variant_name")),
                userId);
    }

    /** Tạo giỏ nếu chưa có rồi khóa dòng giỏ đến hết transaction, để hai lần thêm cùng lúc không ghi đè nhau. */
    public UUID lockCart(UUID userId) {
        db.update("INSERT INTO app.carts(user_id) VALUES (?) ON CONFLICT(user_id) DO NOTHING", userId);
        return db.queryForObject("SELECT id FROM app.carts WHERE user_id=? FOR UPDATE", UUID.class, userId);
    }

    public void saveQuantity(UUID cartId, UUID offerId, int quantity) {
        db.update(
                "INSERT INTO app.cart_items(cart_id,offer_id,quantity) VALUES (?,?,?) ON CONFLICT(cart_id,offer_id) DO UPDATE SET quantity=excluded.quantity",
                cartId,
                offerId,
                quantity);
    }

    public void removeItem(UUID userId, UUID offerId) {
        db.update(
                "DELETE FROM app.cart_items WHERE offer_id=? AND cart_id IN (SELECT id FROM app.carts WHERE user_id=?)",
                offerId,
                userId);
    }

    public void touch(UUID userId) {
        db.update("UPDATE app.carts SET updated_at=now() WHERE user_id=?", userId);
    }
}
