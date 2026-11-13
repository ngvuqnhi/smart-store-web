package vn.nhom05.smartstore.admin.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import java.time.Instant;

/** Độ mới dữ liệu của một nhà cung cấp (khóa JSON snake_case như admin.js đang đọc); thời gian null khi chưa có offer. */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record SupplierFreshness(String id, String name, long offers, Instant lastCrawledAt, Instant lastUpdatedAt) {}
