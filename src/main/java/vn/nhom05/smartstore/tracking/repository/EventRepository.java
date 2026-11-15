package vn.nhom05.smartstore.tracking.repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.nhom05.smartstore.common.CatalogLabels;
import vn.nhom05.smartstore.common.Json;
import vn.nhom05.smartstore.common.Rows;
import vn.nhom05.smartstore.tracking.dto.EventHistoryItem;
import vn.nhom05.smartstore.tracking.dto.EventRequest;

/** Truy cập app.events (hàng đợi sự kiện chờ gửi sang pipeline dữ liệu). */
@Repository
public class EventRepository {
    private final JdbcTemplate db;
    private final Json json;

    public EventRepository(JdbcTemplate db, Json json) {
        this.db = db;
        this.json = json;
    }

    /** productId đã được service đối chiếu với catalog; trùng id thì bỏ qua (trình duyệt gửi lại). */
    public void insert(EventRequest event, UUID userId, String sessionKey, String productId) {
        db.update(
                "INSERT INTO app.events(id,user_id,session_key,event_type,product_key,listing_key,path,payload,occurred_at) VALUES (?,?,?,?,?,?,?,?::jsonb,?) ON CONFLICT(id) DO NOTHING",
                event.id(),
                userId,
                sessionKey,
                event.type(),
                productId,
                event.offerId(),
                event.path(),
                json.write(event.payload()),
                Timestamp.from(event.occurredAt()));
    }

    public List<EventHistoryItem> history(UUID userId, int limit, long offset) {
        // app lưu mã dạng chữ, catalog dùng bigint: đổi kiểu phía app để vẫn dùng được index của catalog.
        return db.query(
                """
                SELECT e.id, e.event_type, e.product_key, e.listing_key, e.path, e.payload, e.occurred_at,
                       p.product_name, s.retailer_name
                FROM app.events e
                LEFT JOIN public.products p
                       ON p.product_key = CASE WHEN e.product_key ~ '^[0-9]{1,18}$' THEN e.product_key::bigint END
                LEFT JOIN public.product_listings o
                       ON o.listing_key = CASE WHEN e.listing_key ~ '^[0-9]{1,18}$' THEN e.listing_key::bigint END
                LEFT JOIN public.retailers s ON s.retailer_key = o.retailer_key
                WHERE e.user_id = ? ORDER BY e.occurred_at DESC, e.id LIMIT ? OFFSET ?
                """,
                (r, n) -> new EventHistoryItem(
                        r.getObject("id", UUID.class),
                        r.getString("event_type"),
                        r.getString("product_key"),
                        r.getString("listing_key"),
                        r.getString("path"),
                        json.object(r.getString("payload")),
                        Rows.instant(r, "occurred_at"),
                        r.getString("product_name"),
                        r.getString("retailer_name") == null
                                ? null
                                : CatalogLabels.retailerName(r.getString("retailer_name"))),
                userId,
                limit,
                offset);
    }
}
