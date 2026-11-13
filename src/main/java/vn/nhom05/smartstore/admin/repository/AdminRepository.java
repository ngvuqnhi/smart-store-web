package vn.nhom05.smartstore.admin.repository;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.nhom05.smartstore.admin.dto.DashboardStats;
import vn.nhom05.smartstore.admin.dto.SupplierFreshness;
import vn.nhom05.smartstore.common.Rows;
import vn.nhom05.smartstore.config.CatalogSchema;

/** Các truy vấn thống kê của trang quản trị (chỉ đọc). */
@Repository
public class AdminRepository {
    private final JdbcTemplate db;
    private final CatalogSchema schema;

    public AdminRepository(JdbcTemplate db, CatalogSchema schema) {
        this.db = db;
        this.schema = schema;
    }

    public DashboardStats dashboard() {
        return db.queryForObject(
                ("""
                SELECT (SELECT count(*) FROM app.users) AS users,
                       (SELECT count(*) FROM app.events) AS events,
                       (SELECT count(*) FROM app.recommendation_requests) AS requests,
                       (SELECT count(*) FROM public.products WHERE is_active) AS products,
                       (SELECT count(*) FROM app.events WHERE synced_at IS NULL) AS pending_events
                """).replace("public.", schema.name() + "."),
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
                SELECT s.retailer_key,s.retailer_name,count(o.listing_key) AS offers,
                       max(ps.observed_at) AS last_crawled_at,max(ps.observed_at) AS last_updated_at
                FROM public.retailers s LEFT JOIN public.product_listings o ON o.retailer_key=s.retailer_key
                LEFT JOIN public.product_listing_snapshots ps ON ps.listing_key=o.listing_key AND ps.is_current
                GROUP BY s.retailer_key,s.retailer_name ORDER BY s.retailer_key
                """,
                (r, n) -> new SupplierFreshness(
                        r.getString("retailer_key"),
                        r.getString("retailer_name"),
                        r.getLong("offers"),
                        Rows.instant(r, "last_crawled_at"),
                        Rows.instant(r, "last_updated_at")));
    }
}
