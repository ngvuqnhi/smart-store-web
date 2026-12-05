package vn.nhom05.smartstore.preference.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import java.time.Instant;
import java.util.List;

@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record ExplicitProfileView(
        int profileVersion,
        boolean completed,
        List<Choice> domains,
        List<Choice> preferredBrands,
        List<Choice> preferredCategories,
        BudgetBand budgetBand,
        Instant updatedAt) {
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Choice(String code, String label, Integer priority) {}

    public static ExplicitProfileView empty() {
        return new ExplicitProfileView(0, false, List.of(), List.of(), List.of(), null, null);
    }
}
