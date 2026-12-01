package vn.nhom05.smartstore.preference.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import java.util.List;

/**
 * Các lựa chọn của khảo sát. domains và budget_bands cố định theo đặc tả; categories và brands đọc từ catalog (nhiều sản
 * phẩm trước), brands có thêm "other". limits là số lựa chọn cho phép, giao diện và API dùng chung.
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record ExplicitProfileOptions(
        List<Option> domains,
        List<Option> categories,
        List<Option> brands,
        List<BudgetBand> budgetBands,
        Limits limits) {
    /** description: ý nghĩa định hướng của lĩnh vực; productCount: số model trong catalog; icon: biểu tượng danh mục. */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Option(String code, String label, String description, Long productCount, String icon) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Limits(int minDomains, int maxDomains, int maxBrands, int maxCategories) {}
}
