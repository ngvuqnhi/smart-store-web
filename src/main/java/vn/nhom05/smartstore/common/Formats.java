package vn.nhom05.smartstore.common;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.text.NumberFormat;
import java.util.Locale;

/** Định dạng dùng chung cho giao diện và tìm kiếm. */
public final class Formats {
    private Formats() {}

    /** Giá kiểu Việt Nam, ví dụ "27.870.000 ₫". */
    public static String money(BigDecimal value) {
        if (value == null) return "Chưa có giá";
        var format = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"));
        format.setMaximumFractionDigits(2);
        return format.format(value) + " ₫";
    }

    /** Bỏ dấu và viết thường để "man hinh" khớp "Màn hình". */
    public static String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replace('đ', 'd');
    }
}
