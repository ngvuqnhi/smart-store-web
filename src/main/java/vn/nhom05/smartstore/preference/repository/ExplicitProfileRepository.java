package vn.nhom05.smartstore.preference.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.nhom05.smartstore.common.Json;
import vn.nhom05.smartstore.common.Rows;

/** Truy cập app.explicit_profiles: mỗi tài khoản tối đa một hồ sơ, các mảng mã lưu dạng jsonb giữ thứ tự chọn. */
@Repository
public class ExplicitProfileRepository {
    public record Row(
            List<String> domains,
            List<String> brands,
            List<String> categories,
            String budgetBand,
            int version,
            Instant updatedAt) {}

    private final JdbcTemplate db;
    private final Json json;

    public ExplicitProfileRepository(JdbcTemplate db, Json json) {
        this.db = db;
        this.json = json;
    }

    public Optional<Row> find(UUID userId) {
        return db
                .query(
                        """
                        SELECT domains::text AS domains, preferred_brands::text AS brands,
                               preferred_categories::text AS categories, budget_band, profile_version, updated_at
                        FROM app.explicit_profiles WHERE user_id=?
                        """,
                        (r, n) -> new Row(
                                json.strings(r.getString("domains")),
                                json.strings(r.getString("brands")),
                                json.strings(r.getString("categories")),
                                r.getString("budget_band"),
                                r.getInt("profile_version"),
                                Rows.instant(r, "updated_at")),
                        userId)
                .stream()
                .findFirst();
    }

    public boolean exists(UUID userId) {
        return !db.queryForList("SELECT 1 FROM app.explicit_profiles WHERE user_id=?", userId)
                .isEmpty();
    }

    /** Tạo hoặc thay toàn bộ hồ sơ trong một câu lệnh; mỗi lần lưu tăng profile_version. Trả về phiên bản mới. */
    public int save(
            UUID userId, List<String> domains, List<String> brands, List<String> categories, String budgetBand) {
        return db.queryForObject(
                """
                INSERT INTO app.explicit_profiles(user_id,domains,preferred_brands,preferred_categories,budget_band)
                VALUES (?,?::jsonb,?::jsonb,?::jsonb,?)
                ON CONFLICT (user_id) DO UPDATE SET domains=excluded.domains, preferred_brands=excluded.preferred_brands,
                    preferred_categories=excluded.preferred_categories, budget_band=excluded.budget_band,
                    profile_version=app.explicit_profiles.profile_version + 1, updated_at=now()
                RETURNING profile_version
                """,
                Integer.class,
                userId,
                json.write(domains),
                json.write(brands),
                json.write(categories),
                budgetBand);
    }
}
