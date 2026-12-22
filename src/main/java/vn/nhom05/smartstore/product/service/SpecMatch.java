package vn.nhom05.smartstore.product.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import vn.nhom05.smartstore.common.Formats;

/** So khớp bộ lọc RAM, ổ cứng ("16gb", "1tb") với cấu hình đọc từ tên hoặc thông số sản phẩm. */
final class SpecMatch {
    static final Map<String, List<String>> SPEC_NAMES = Map.of(
            "ram", withCodes("Dung lượng RAM", "Bộ nhớ RAM", "RAM"),
            "storage", withCodes("Ổ cứng", "Dung lượng ổ cứng", "Bộ nhớ trong", "Dung lượng lưu trữ"));
    /** Thông số chỉ dùng để đặt nhãn phiên bản khi tên không ghi CPU, GPU; không dùng cho bộ lọc hay gom so giá. */
    static final Map<String, List<String>> LABEL_SPECS =
            Map.of("cpu", withCodes("CPU"), "gpu", withCodes("Card đồ họa", "GPU", "Card màn hình", "Chip đồ họa"));
    /** Thông số chỉ dùng cho bộ lọc kích thước màn hình khi tên không ghi inch; không dùng để gom so giá. */
    static final Map<String, List<String>> TRAIT_SPECS = Map.of("screen", withCodes("Kích thước màn hình"));

    private static final Pattern VALUE = Pattern.compile("(\\d{1,4})(gb|tb)");

    private final String filter;
    private final int gb;

    private SpecMatch(String filter, int gb) {
        this.filter = filter;
        this.gb = gb;
    }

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

    boolean matches(String compactName, Map<String, String> specs) {
        return matches(ProductConfig.of(compactName, specs));
    }

    static String compact(String text) {
        return Formats.normalize(text)
                .replaceAll("(\\d)\\s+(gb|tb)\\b", "$1$2")
                .replaceAll("\\s+", " ")
                .trim();
    }

    static String filterOf(String specName) {
        return Stream.of(SPEC_NAMES, LABEL_SPECS, TRAIT_SPECS)
                .flatMap(specs -> specs.entrySet().stream())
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
