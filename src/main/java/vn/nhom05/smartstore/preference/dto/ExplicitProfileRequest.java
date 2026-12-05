package vn.nhom05.smartstore.preference.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import jakarta.validation.constraints.Size;
import java.util.List;

@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record ExplicitProfileRequest(
        @Size(max = 10) List<@Size(max = 80) String> domains,
        @Size(max = 10) List<@Size(max = 80) String> preferredBrands,
        @Size(max = 10) List<@Size(max = 80) String> preferredCategories,
        @Size(max = 20) String budgetBand) {}
