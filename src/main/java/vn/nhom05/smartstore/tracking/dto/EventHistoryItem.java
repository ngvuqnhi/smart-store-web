package vn.nhom05.smartstore.tracking.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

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
