package vn.nhom05.smartstore.tracking.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Một sự kiện từ tracking.js; id do trình duyệt tạo để gửi lại không bị ghi trùng. */
public record EventRequest(
        @NotNull UUID id,
        @NotBlank @Size(max = 40) String type,
        @NotNull Instant occurredAt,
        @Size(max = 500) String path,
        @Size(max = 120) String productId,
        String offerId,
        @NotNull Map<String, Object> payload) {}
