package vn.nhom05.smartstore.tracking.dto;

import java.util.List;
import java.util.UUID;

public record EventBatchResult(List<UUID> acceptedIds, boolean ignored) {}
