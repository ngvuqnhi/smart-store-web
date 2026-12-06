package vn.nhom05.smartstore.product.dto;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;

/** Ngưỡng cảnh báo 3 ngày, giống màn hình độ mới dữ liệu của trang quản trị. */
public record DataFreshness(String state, String label, String detail) {
    public static DataFreshness at(String timestamp, Instant now) {
        if (timestamp != null) {
            try {
                Instant observed = Instant.parse(timestamp);
                if (!observed.isAfter(now.plusSeconds(300))) {
                    long days = Duration.between(observed, now).toDays();
                    if (days >= 3)
                        return new DataFreshness(
                                "stale",
                                "Dữ liệu cũ · " + days + " ngày",
                                "Giá và tình trạng hàng đã được ghi nhận từ " + days
                                        + " ngày trước. Kiểm tra lại tại nhà bán trước khi mua.");
                    return new DataFreshness(
                            "recent",
                            "Mới ghi nhận",
                            "Giá và tình trạng hàng theo lần ghi nhận gần nhất, có thể thay đổi tại nhà bán.");
                }
            } catch (DateTimeParseException ignored) {
                // Thiếu, sai định dạng hoặc ở tương lai thì không xác định được độ mới.
            }
        }
        return new DataFreshness(
                "unknown",
                "Chưa rõ thời điểm cập nhật",
                "Chưa xác định được độ mới của giá và tình trạng hàng. Kiểm tra lại tại nhà bán trước khi mua.");
    }
}
