package vn.nhom05.smartstore.user.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import java.time.Instant;
import java.util.UUID;

/** Một dòng trong bảng tài khoản của trang quản trị (khóa JSON dạng snake_case như admin.js đang đọc). */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record UserSummary(UUID id, String email, String fullName, String role, String status, Instant createdAt) {}
