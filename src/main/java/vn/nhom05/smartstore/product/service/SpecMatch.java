package vn.nhom05.smartstore.product.service;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import vn.nhom05.smartstore.common.Formats;

/**
 * Bộ lọc cấu hình khi đề xuất (RAM, ổ cứng): khớp thông số của pipeline hoặc tên sản phẩm. Giá trị dạng 16GB/1TB,
 * không phân biệt hoa thường/khoảng trắng, và không khớp nhầm 16GB trong 116GB.
 */
final class SpecMatch {
    /**
     * Tên thông số pipeline dùng cho từng bộ lọc. Chỉ khoảng một nửa laptop có thông số RAM, nên vẫn cần khớp theo tên.
     */
    static final Map<String, List<String>> SPEC_NAMES = Map.of(
            "ram", List.of("Dung lượng RAM", "Bộ nhớ RAM", "RAM", "laptop_ram"),
            "storage", List.of("Ổ cứng", "Dung lượng ổ cứng", "Bộ nhớ trong", "Dung lượng lưu trữ"));

    private static final Pattern VALUE = Pattern.compile("\\d{1,4}(gb|tb)");

    private final String filter;
    private final Pattern token;
    private final Pattern inName;

    private SpecMatch(String filter, String value) {
        this.filter = filter;
        String token = "(?<![0-9.])" + value; // value chỉ gồm chữ số và gb/tb nên không cần thoát ký tự regex
        this.token = Pattern.compile(token);
        // Tên sản phẩm có cả RAM lẫn bộ nhớ trong/thẻ nhớ ("Thẻ nhớ MicroSD 32GB"): chỉ tính là RAM khi dung lượng
        // đứng cạnh chữ RAM/DDR hoặc nằm trong dãy cấu hình kiểu laptop "(i5 1235U/ 16GB/ 512GB SSD/ ...)".
        this.inName = filter.equals("ram")
                ? Pattern.compile(
                        "(ram|ddr)[^/]{0,20}" + token + "|" + token + "[^/]{0,20}(ram|ddr)|/\\s*" + value + "\\s*/")
                : this.token;
    }

    /** filter: ram | storage. Trả null nếu value không đúng dạng 16GB, 1TB. */
    static SpecMatch of(String filter, String value) {
        String compact = compact(value);
        return VALUE.matcher(compact).matches() ? new SpecMatch(filter, compact) : null;
    }

    /** compactName và giá trị trong specs đã qua {@link #compact}; specs: bộ lọc → các giá trị nối bằng " | ". */
    boolean matches(String compactName, Map<String, String> specs) {
        return inName.matcher(compactName).find()
                || token.matcher(specs.getOrDefault(filter, "")).find();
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
}
