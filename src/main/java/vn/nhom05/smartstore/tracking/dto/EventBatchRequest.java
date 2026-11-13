package vn.nhom05.smartstore.tracking.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

public record EventBatchRequest(@NotEmpty @Size(max = 50) List<@Valid EventRequest> events) {}
