package vn.nhom05.smartstore.preference.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import java.util.List;

@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record ExplicitProfileOptions(
        List<Option> domains,
        List<Option> categories,
        List<Option> brands,
        List<BudgetBand> budgetBands,
        Limits limits) {
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Option(String code, String label, String description, Long productCount, String icon) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Limits(int minDomains, int maxDomains, int maxBrands, int maxCategories) {}
}
