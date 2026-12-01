package vn.nhom05.smartstore.preference.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

/**
 * Khoảng ngân sách tham khảo (không phải ngân sách tối đa bắt buộc). minVnd/maxVnd null khi không giới hạn phía đó:
 * over_50m không có max, flexible không có khoảng. under_10m là 0 đến dưới 10 triệu.
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record BudgetBand(String code, String label, Long minVnd, Long maxVnd) {}
