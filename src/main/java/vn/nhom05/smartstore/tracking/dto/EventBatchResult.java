package vn.nhom05.smartstore.tracking.dto;

import java.util.List;
import java.util.UUID;

/** ignored=true: tài khoản tắt ghi nhận hoặc là admin, nên sự kiện được nhận nhưng không lưu. */
public record EventBatchResult(List<UUID> acceptedIds, boolean ignored) {}
