package vn.nhom05.smartstore.tracking.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record EventRequest(
        @NotNull UUID id,
        @NotBlank @Size(max = 40) String type,
        @NotNull Instant occurredAt,
        @Size(max = 500) String path,
        @Size(max = 120) String productId,
        String offerId,
        @NotNull Map<String, Object> payload) {}
