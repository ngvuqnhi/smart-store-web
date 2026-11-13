package vn.nhom05.smartstore.cart.repository;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.nhom05.smartstore.config.CatalogSchema;

/** Truy cập app.carts và app.cart_items (mỗi tài khoản một giỏ). */
@Repository
public class CartRepository {
    /** Một dòng giỏ kèm tên để hiển thị; giá và tình trạng lấy từ catalog. */
    public record Line(String offerId, int quantity, String productName, String variantName) {}

    private final JdbcTemplate db;
    private final CatalogSchema schema;

    public CartRepository(JdbcTemplate db, CatalogSchema schema) {
        this.db = db;
        this.schema = schema;
    }

    public List<Line> lines(UUID userId) {
        return db.query(
                ("""
                SELECT i.listing_key,i.quantity,p.product_name AS product_name,l.product_url AS variant_name
                FROM app.cart_items i JOIN app.carts c ON c.id=i.cart_id
                JOIN public.product_listings l ON l.listing_key::text=i.listing_key
                JOIN public.products p ON p.product_key=l.product_key
                WHERE c.user_id=? ORDER BY i.added_at,i.listing_key
                """).replace("public.", schema.name() + "."),
                (r, n) -> new Line(
                        r.getString("listing_key"),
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

    public void touch(UUID userId) {
        db.update("UPDATE app.carts SET updated_at=now() WHERE user_id=?", userId);
    }
}
