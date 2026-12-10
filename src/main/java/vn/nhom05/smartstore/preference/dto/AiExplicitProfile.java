package vn.nhom05.smartstore.preference.dto;

import java.time.Instant;
import java.util.List;

/** Hồ sơ trả cho máy chủ AI: tên field camelCase theo hợp đồng với nhóm AI, khác các API snake_case của web. */
public record AiExplicitProfile(int profileVersion, Instant generatedAt, Profile explicitProfile) {
    public record Profile(
            List<String> domains, List<String> preferredBrands, List<String> preferredCategories, Budget budgetBand) {}

    public record Budget(String code, Long minVnd, Long maxVnd) {}
}
