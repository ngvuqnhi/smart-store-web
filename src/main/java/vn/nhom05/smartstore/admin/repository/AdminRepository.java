package vn.nhom05.smartstore.admin.repository;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.nhom05.smartstore.admin.dto.DashboardStats;
import vn.nhom05.smartstore.admin.dto.SupplierFreshness;
import vn.nhom05.smartstore.common.Rows;

/** Các truy vấn thống kê của trang quản trị (chỉ đọc). */
@Repository
public class AdminRepository {
    private final JdbcTemplate db;

    public AdminRepository(JdbcTemplate db) {
        this.db = db;
    }

    public DashboardStats dashboard() {
        return db.queryForObject(
                """
                SELECT (SELECT count(*) FROM app.users) AS users,
                       (SELECT count(*) FROM app.events) AS events,
                       (SELECT count(*) FROM app.recommendation_requests) AS requests,
                       (SELECT count(*) FROM serving.products WHERE active) AS products,
                       (SELECT count(*) FROM app.events WHERE synced_at IS NULL) AS pending_events
                """,
                (r, n) -> new DashboardStats(
                        r.getLong("users"),
                        r.getLong("events"),
                        r.getLong("requests"),
                        r.getLong("products"),
                        r.getLong("pending_events")));
    }

    public List<SupplierFreshness> catalogStatus() {
        return db.query(
                """
                SELECT s.id,s.name,count(o.id) AS offers,
                       max(o.crawled_at) AS last_crawled_at,max(o.updated_at) AS last_updated_at
                FROM serving.suppliers s LEFT JOIN serving.offers o ON o.supplier_id=s.id
                GROUP BY s.id,s.name ORDER BY s.id
                """,
                (r, n) -> new SupplierFreshness(
                        r.getString("id"),
                        r.getString("name"),
                        r.getLong("offers"),
                        Rows.instant(r, "last_crawled_at"),
                        Rows.instant(r, "last_updated_at")));
    }
}
