package vn.nhom05.smartstore.tracking.repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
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

    /** productId đã được service đối chiếu với offer; trùng id thì bỏ qua (trình duyệt gửi lại). */
    public void insert(EventRequest event, UUID userId, String sessionKey, String productId) {
        db.update(
                "INSERT INTO app.events(id,user_id,session_key,event_type,product_id,offer_id,path,payload,occurred_at) VALUES (?,?,?,?,?,?,?,?::jsonb,?) ON CONFLICT(id) DO NOTHING",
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
        return db.query(
                """
                SELECT e.id,e.event_type,e.product_id,e.offer_id,e.path,e.payload,e.occurred_at,
                       p.name AS product_name,s.name AS supplier_name
                FROM app.events e
                LEFT JOIN serving.products p ON p.id=e.product_id
                LEFT JOIN serving.offers o ON o.id=e.offer_id
                LEFT JOIN serving.suppliers s ON s.id=o.supplier_id
                WHERE e.user_id=? ORDER BY e.occurred_at DESC,e.id LIMIT ? OFFSET ?
                """,
                (r, n) -> new EventHistoryItem(
                        r.getObject("id", UUID.class),
                        r.getString("event_type"),
                        r.getString("product_id"),
                        r.getObject("offer_id", UUID.class),
                        r.getString("path"),
                        json.object(r.getString("payload")),
                        Rows.instant(r, "occurred_at"),
                        r.getString("product_name"),
                        r.getString("supplier_name")),
                userId,
                limit,
                offset);
    }
}
