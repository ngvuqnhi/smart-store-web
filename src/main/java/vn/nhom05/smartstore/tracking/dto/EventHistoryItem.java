package vn.nhom05.smartstore.tracking.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Một sự kiện trong lịch sử hoạt động, kèm tên sản phẩm và nhà bán để trang cá nhân hiển thị câu dễ hiểu. */
public record EventHistoryItem(
        UUID id,
        String type,
        String productId,
        String offerId,
        String path,
        Map<String, Object> payload,
        Instant occurredAt,
        String productName,
        String supplierName) {}
