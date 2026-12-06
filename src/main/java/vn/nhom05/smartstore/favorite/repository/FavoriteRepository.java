package vn.nhom05.smartstore.favorite.repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.nhom05.smartstore.common.Rows;

@Repository
public class FavoriteRepository {
    public record Row(String productId, Instant addedAt, String productName) {}

    private final JdbcTemplate db;

    public FavoriteRepository(JdbcTemplate db) {
        this.db = db;
    }

    public List<Row> list(UUID userId) {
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

    public void lockUser(UUID userId) {
        db.queryForObject("SELECT id FROM app.users WHERE id=? FOR UPDATE", UUID.class, userId);
    }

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
