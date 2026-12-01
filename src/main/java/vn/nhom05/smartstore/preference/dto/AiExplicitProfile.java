package vn.nhom05.smartstore.preference.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import java.time.Instant;
import java.util.List;

/**
 * Hồ sơ cho AI (API nội bộ): chỉ mã chuẩn và khoảng giá đã chuẩn hóa, không nhãn, không dữ liệu tài khoản. Chưa có hồ sơ
 * thì profile_version 0 và các giá trị rỗng. AI đọc một lần ở đầu mỗi lượt chat và giữ profile_version cho lượt đó.
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record AiExplicitProfile(int profileVersion, Instant generatedAt, Profile explicitProfile) {
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Profile(
            List<String> domains, List<String> preferredBrands, List<String> preferredCategories, Budget budgetBand) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Budget(String code, Long minVnd, Long maxVnd) {}
}
