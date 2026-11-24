package vn.nhom05.smartstore.admin.repository;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.nhom05.smartstore.admin.dto.DashboardStats;
import vn.nhom05.smartstore.admin.dto.SupplierFreshness;
import vn.nhom05.smartstore.common.CatalogLabels;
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
                       (SELECT count(*) FROM public.products) AS products,
                       (SELECT count(*) FROM app.events WHERE synced_at IS NULL) AS pending_events
                """,
                (r, n) -> new DashboardStats(
                        r.getLong("users"),
                        r.getLong("events"),
                        r.getLong("requests"),
                        r.getLong("products"),
                        r.getLong("pending_events")));
    }

    /**
     * Mỗi nhà bán: số listing (khớp số trên trang nhà bán), lần ghi nhận giá gần nhất và lần pipeline thấy listing gần
     * nhất. Không lọc is_active/is_current: đó là cờ chất lượng của bản Gold, không phải trạng thái bán; nhà bán có crawl
     * cũ (ví dụ FPT Shop dừng ở 20/10) hiện đúng ngày crawl cuối để quản trị thấy nguồn bị chậm.
     */
    public List<SupplierFreshness> catalogStatus() {
        return db.query(
                """
                SELECT s.retailer_key, s.retailer_name,
                       (SELECT count(*) FROM public.product_listings o WHERE o.retailer_key = s.retailer_key) AS offers,
                       (SELECT max(ps.observed_at) FROM public.product_listing_snapshots ps
                        JOIN public.product_listings o ON o.listing_key = ps.listing_key
                        WHERE o.retailer_key = s.retailer_key) AS last_crawled_at,
                       (SELECT max(o.last_seen_at) FROM public.product_listings o
                        WHERE o.retailer_key = s.retailer_key) AS last_updated_at
                FROM public.retailers s ORDER BY s.retailer_key
                """,
                (r, n) -> new SupplierFreshness(
                        r.getString("retailer_key"),
                        CatalogLabels.retailerName(r.getString("retailer_name")),
                        r.getLong("offers"),
                        Rows.instant(r, "last_crawled_at"),
                        Rows.instant(r, "last_updated_at")));
    }
}
