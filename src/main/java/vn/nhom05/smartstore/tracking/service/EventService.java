package vn.nhom05.smartstore.tracking.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.common.Json;
import vn.nhom05.smartstore.product.service.CatalogService;
import vn.nhom05.smartstore.tracking.dto.EventBatchRequest;
import vn.nhom05.smartstore.tracking.dto.EventBatchResult;
import vn.nhom05.smartstore.tracking.dto.EventHistoryItem;
import vn.nhom05.smartstore.tracking.dto.EventRequest;
import vn.nhom05.smartstore.tracking.repository.EventRepository;
import vn.nhom05.smartstore.user.service.AccountService;

/** Kiểm tra và lưu hành vi người dùng; danh sách loại sự kiện xem docs/tracking-events.md. */
@Service
public class EventService {
    private static final Set<String> TYPES = Set.of(
            "page_view",
            "product_view",
            "search",
            "add_to_cart",
            "recommendation_view",
            "chatbot_open",
            "outbound_click");
    private static final Set<String> NEEDS_OFFER = Set.of("add_to_cart", "outbound_click");
    private static final int MAX_PAYLOAD_CHARS = 4000;
    private static final int MAX_PAYLOAD_FIELDS = 10;

    private final EventRepository events;
    private final AccountService accounts;
    private final CatalogService catalog;
    private final Json json;

    public EventService(EventRepository events, AccountService accounts, CatalogService catalog, Json json) {
        this.events = events;
        this.accounts = accounts;
        this.catalog = catalog;
        this.json = json;
    }

    /** Cả lô hợp lệ thì mới lưu; một sự kiện sai làm cả lô bị từ chối (tracking.js sẽ gửi lại từng cái). */
    @Transactional
    public EventBatchResult record(UUID userId, String sessionKey, EventBatchRequest batch) {
        var account = userId == null ? null : accounts.byId(userId);
        // Hành vi của admin (xem để kiểm tra) không phải hành vi mua sắm, nên không ghi và không gửi sang DE.
        boolean optedOut = account != null && (account.trackingOptOut() || "ADMIN".equals(account.role()));
        List<UUID> accepted = new ArrayList<>();
        for (EventRequest event : batch.events()) {
            String productId = validate(event);
            if (!optedOut) events.insert(event, userId, sessionKey, productId);
            accepted.add(event.id());
        }
        return new EventBatchResult(accepted, optedOut);
    }

    /** Kiểm tra một sự kiện và trả về productId (lấy từ offer nếu có, để hai mã luôn khớp). */
    private String validate(EventRequest event) {
        if (!TYPES.contains(event.type())
                || json.write(event.payload()).length() > MAX_PAYLOAD_CHARS
                || event.payload().size() > MAX_PAYLOAD_FIELDS)
            throw ApiException.invalid("Loại hoặc payload sự kiện không hợp lệ.");
        if (event.occurredAt().isAfter(Instant.now().plusSeconds(300)))
            throw ApiException.invalid("Thời gian sự kiện ở tương lai.");
        if (event.path() != null && !event.path().startsWith("/"))
            throw ApiException.invalid("Path phải là đường dẫn tương đối.");
        String productId = event.productId();
        if (event.offerId() != null) {
            var offer = catalog.offer(event.offerId(), true);
            if (productId != null && !productId.equals(offer.productId()))
                throw ApiException.invalid("Sản phẩm và chào bán không khớp.");
            productId = offer.productId();
        }
        if (NEEDS_OFFER.contains(event.type()) && event.offerId() == null)
            throw ApiException.invalid("Sự kiện cần offerId.");
        if (event.type().equals("product_view") && productId == null)
            throw ApiException.invalid("Sự kiện cần productId.");
        // Catalog nằm ở schema của pipeline nên không có khóa ngoại: kiểm tra mã sản phẩm ở đây.
        if (event.offerId() == null && productId != null && !catalog.productExists(productId))
            throw ApiException.invalid("Sản phẩm không tồn tại.");
        return productId;
    }

    public List<EventHistoryItem> history(UUID userId, int page, int size) {
        if (page < 0 || page > 1_000_000 || size < 1 || size > 100)
            throw ApiException.invalid("Phân trang không hợp lệ.");
        return events.history(userId, size, (long) page * size);
    }
}
