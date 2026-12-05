package vn.nhom05.smartstore.preference.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record BudgetBand(String code, String label, Long minVnd, Long maxVnd) {}
