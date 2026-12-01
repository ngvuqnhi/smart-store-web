package vn.nhom05.smartstore.preference.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Câu trả lời khảo sát, thay toàn bộ hồ sơ (PUT). Số lượng và mã hợp lệ do service kiểm tra: domains 1–2 (mục đầu là
 * chính), preferred_brands 0–3, preferred_categories 0–4, budget_band null hoặc một mã. Khóa JSON snake_case như đặc tả.
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record ExplicitProfileRequest(
        @Size(max = 10) List<@Size(max = 80) String> domains,
        @Size(max = 10) List<@Size(max = 80) String> preferredBrands,
        @Size(max = 10) List<@Size(max = 80) String> preferredCategories,
        @Size(max = 20) String budgetBand) {}
