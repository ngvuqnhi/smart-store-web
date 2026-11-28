package vn.nhom05.smartstore.product.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import vn.nhom05.smartstore.common.Formats;

/**
 * Bộ lọc cấu hình khi đề xuất (RAM, ổ cứng), giá trị dạng 16GB/1TB. So với cấu hình đã đọc của tin ({@link
 * ProductConfig}): ưu tiên thông số của pipeline, thiếu thì đọc tên theo vị trí (RAM 16GB không khớp bộ lọc ổ cứng
 * 16GB). Tin không rõ cấu hình thì không khớp.
 */
final class SpecMatch {
    /**
     * Tên thông số cho từng bộ lọc: tên tiếng Việt của các nhà bán, cộng các mã của CellphoneS mà trang chi tiết hiển thị
     * bằng đúng tên đó (bảng {@link SpecLabels}, ví dụ laptop_ram, o_cung_laptop, hdd_sdd).
     */
    static final Map<String, List<String>> SPEC_NAMES = Map.of(
            "ram", withCodes("Dung lượng RAM", "Bộ nhớ RAM", "RAM"),
            "storage", withCodes("Ổ cứng", "Dung lượng ổ cứng", "Bộ nhớ trong", "Dung lượng lưu trữ"));

    private static final Pattern VALUE = Pattern.compile("(\\d{1,4})(gb|tb)");

    private final String filter;
    private final int gb;

    private SpecMatch(String filter, int gb) {
        this.filter = filter;
        this.gb = gb;
    }

    /** filter: ram | storage. Trả null nếu value không đúng dạng 16GB, 1TB. */
    static SpecMatch of(String filter, String value) {
        var m = VALUE.matcher(compact(value));
        if (!m.matches()) return null;
        int amount = Integer.parseInt(m.group(1));
        return new SpecMatch(filter, m.group(2).equals("tb") ? amount * 1024 : amount);
    }

    boolean matches(ProductConfig config) {
        Integer value = filter.equals("ram") ? config.ramGb() : config.storageGb();
        return value != null && value == gb;
    }

    /** compactName và giá trị trong specs đã qua {@link #compact}; specs: bộ lọc → các giá trị nối bằng " | ". */
    boolean matches(String compactName, Map<String, String> specs) {
        return matches(ProductConfig.of(compactName, specs));
    }

    /**
     * Bỏ dấu, viết thường, gộp số với đơn vị ("16 GB" thành "16gb") và gộp khoảng trắng thừa. Giữ khoảng trắng giữa các
     * từ để "P3-512 512GB" không thành "512512gb".
     */
    static String compact(String text) {
        return Formats.normalize(text)
                .replaceAll("(\\d)\\s+(gb|tb)\\b", "$1$2")
                .replaceAll("\\s+", " ")
                .trim();
    }

    /** Bộ lọc dùng thông số này, hoặc null. */
    static String filterOf(String specName) {
        return SPEC_NAMES.entrySet().stream()
                .filter(e -> e.getValue().contains(specName))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElse(null);
    }

    private static List<String> withCodes(String... names) {
        List<String> all = new ArrayList<>(List.of(names));
        for (String name : names) all.addAll(SpecLabels.codesFor(name));
        return List.copyOf(all);
    }
}
