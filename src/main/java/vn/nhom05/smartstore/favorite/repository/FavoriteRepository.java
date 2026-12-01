package vn.nhom05.smartstore.favorite.repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.nhom05.smartstore.common.Rows;

/** Truy cập app.favorites. product_key là mã sản phẩm của catalog (lưu dạng chữ). */
@Repository
public class FavoriteRepository {
    /** productName lấy từ catalog; null nếu sản phẩm đã rời catalog. */
    public record Row(String productId, Instant addedAt, String productName) {}

    private final JdbcTemplate db;

    public FavoriteRepository(JdbcTemplate db) {
        this.db = db;
    }

    /** Mới lưu trước. */
    public List<Row> list(UUID userId) {
        // app lưu mã dạng chữ, catalog dùng bigint: đổi kiểu phía app để vẫn dùng được index của catalog.
        return db.query(
                """
                SELECT f.product_key, f.created_at, p.product_name
                FROM app.favorites f
                LEFT JOIN public.products p
                       ON p.product_key = CASE WHEN f.product_key ~ '^[0-9]{1,18}$' THEN f.product_key::bigint END
                WHERE f.user_id = ? ORDER BY f.created_at DESC, f.product_key
                """,
                (r, n) ->
                        new Row(r.getString("product_key"), Rows.instant(r, "created_at"), r.getString("product_name")),
                userId);
    }

    public List<String> ids(UUID userId) {
        return db.queryForList(
                "SELECT product_key FROM app.favorites WHERE user_id=? ORDER BY created_at DESC", String.class, userId);
    }

    public int count(UUID userId) {
        return db.queryForObject("SELECT count(*) FROM app.favorites WHERE user_id=?", Integer.class, userId);
    }

    /** Lưu lại sản phẩm đã có thì không đổi gì (giữ thời điểm lưu đầu tiên). */
    public void add(UUID userId, String productId) {
        db.update(
                "INSERT INTO app.favorites(user_id,product_key) VALUES (?,?) ON CONFLICT (user_id,product_key) DO NOTHING",
                userId,
                productId);
    }

    public void remove(UUID userId, String productId) {
        db.update("DELETE FROM app.favorites WHERE user_id=? AND product_key=?", userId, productId);
    }
}
