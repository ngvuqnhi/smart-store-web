package vn.nhom05.smartstore.tracking.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** Từng sự kiện phải có mặt: {"events":[null]} là dữ liệu sai, trả 400 thay vì lỗi máy chủ. */
public record EventBatchRequest(@NotEmpty @Size(max = 50) List<@NotNull @Valid EventRequest> events) {}
