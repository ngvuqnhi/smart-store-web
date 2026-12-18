package vn.nhom05.smartstore.common;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.text.NumberFormat;
import java.util.Locale;

public final class Formats {
    private Formats() {}

    public static String money(BigDecimal value) {
        if (value == null) return "Liên hệ nhà bán";
        var format = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"));
        format.setMaximumFractionDigits(2);
        return format.format(value) + " ₫";
    }

    /** Dung lượng theo GB: "512 GB", tròn TB thì "1 TB"; {@code null} giữ nguyên. */
    public static String capacity(Integer gb) {
        if (gb == null) return null;
        return gb >= 1024 && gb % 1024 == 0 ? gb / 1024 + " TB" : gb + " GB";
    }

    public static String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replace('đ', 'd');
    }
}
