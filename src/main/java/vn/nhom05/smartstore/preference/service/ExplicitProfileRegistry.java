package vn.nhom05.smartstore.preference.service;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import vn.nhom05.smartstore.preference.dto.BudgetBand;
import vn.nhom05.smartstore.preference.dto.ExplicitProfileOptions.Option;

/** Lựa chọn cố định của khảo sát sở thích: lĩnh vực công việc, mức ngân sách, mục "hãng khác". */
final class ExplicitProfileRegistry {
    private ExplicitProfileRegistry() {}

    static final Map<String, Option> DOMAINS = byCode(List.of(
            domain("education", "Giáo dục", "Học tập, giảng dạy, trình chiếu, di chuyển, dùng lâu", "book"),
            domain(
                    "software_development",
                    "Phát triển phần mềm",
                    "IDE, đa nhiệm, RAM, CPU, nâng cấp, máy ảo/container",
                    "code"),
            domain(
                    "it_operations",
                    "Vận hành hệ thống / IT",
                    "Ổn định, đa nhiệm, kết nối, RAM, nâng cấp, quản trị",
                    "server"),
            domain(
                    "it_consulting",
                    "Tư vấn giải pháp IT",
                    "Nhiều bối cảnh, cơ động, kết nối, độ tin cậy, trình bày",
                    "briefcase"),
            domain("content_creation", "Sáng tạo nội dung", "Màn hình, CPU/GPU, lưu trữ, màu sắc, xuất file", "camera"),
            domain(
                    "streaming",
                    "Livestream / phát trực tiếp",
                    "Webcam/mic, GPU, encoding, kết nối, tản nhiệt",
                    "broadcast"),
            domain("gaming", "Chơi game", "GPU, hiệu năng, màn hình tần số quét cao, tản nhiệt", "gamepad"),
            domain("design", "Thiết kế / đồ họa", "Màn hình, màu sắc, GPU, RAM, lưu trữ", "pen"),
            domain("office_productivity", "Văn phòng / hành chính", "Ổn định, gọn nhẹ, pin, webcam, bàn phím", "doc"),
            domain("business", "Kinh doanh / quản lý", "Cơ động, họp trực tuyến, pin, độ bền, bảo hành", "chart"),
            domain("general", "Nhu cầu phổ thông", "Cân bằng, dễ dùng, giá trị tổng thể", "star")));

    static final Map<String, BudgetBand> BUDGETS = byBand(List.of(
            new BudgetBand("under_10m", "Dưới 10 triệu", 0L, 10_000_000L),
            new BudgetBand("10m_15m", "10–15 triệu", 10_000_000L, 15_000_000L),
            new BudgetBand("15m_20m", "15–20 triệu", 15_000_000L, 20_000_000L),
            new BudgetBand("20m_30m", "20–30 triệu", 20_000_000L, 30_000_000L),
            new BudgetBand("30m_50m", "30–50 triệu", 30_000_000L, 50_000_000L),
            new BudgetBand("over_50m", "Trên 50 triệu", 50_000_000L, null),
            new BudgetBand("flexible", "Chưa xác định / linh hoạt", null, null)));

    static final Option OTHER_BRAND =
            new Option("other", "Khác", "Thương hiệu khác chưa có trong danh sách", null, null);

    private static Option domain(String code, String label, String description, String icon) {
        return new Option(code, label, description, null, icon);
    }

    private static Map<String, Option> byCode(List<Option> options) {
        Map<String, Option> map = new LinkedHashMap<>();
        options.forEach(o -> map.put(o.code(), o));
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, BudgetBand> byBand(List<BudgetBand> bands) {
        Map<String, BudgetBand> map = new LinkedHashMap<>();
        bands.forEach(b -> map.put(b.code(), b));
        return Collections.unmodifiableMap(map);
    }
}
