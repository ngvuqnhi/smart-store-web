package vn.nhom05.smartstore.product.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Tách một nhóm product_group_key gom nhầm (một nhà bán xuất hiện nhiều lần, ví dụ "HP EliteBook 6 G1i" gom 35 cấu hình)
 * thành các model thật, dựa vào mã máy đầy đủ trong tên (BQ9M6PT, 21QX00LJVN, VX2758A-2K-PRO-3). Chỉ ghép hai sản phẩm
 * của hai nhà bán khác nhau khi cùng chứa một mã, và mã đó không lặp lại ở hai sản phẩm của cùng một nhà bán.
 */
final class ModelCodes {
    /** Một sản phẩm trong nhóm: retailers là các nhà bán có listing đang bán. */
    record Item(long key, String name, long[] retailers) {}

    private static final Pattern SEPARATORS = Pattern.compile("[\\s()\\[\\]/,;:+|]+");
    private static final Pattern TOKEN = Pattern.compile("[A-Z0-9][A-Z0-9-]*[A-Z0-9]");

    /** Thông số, không phải mã máy: dung lượng, tần số, độ phân giải, mã CPU/GPU/RAM, hệ điều hành. */
    private static final List<Pattern> NOT_MODEL = List.of(
            Pattern.compile("\\d+(GB|TB|MB|HZ|MHZ|GHZ|MS|W|WH|MAH|K|CD|NITS|INCH|MM|CM|P)"),
            Pattern.compile("\\d{3,4}X\\d{3,4}"),
            Pattern.compile("\\d{3,5}[A-Z]{1,3}"),
            Pattern.compile("(I|R|U)[3579]-\\d{3,5}[A-Z]{0,3}"),
            Pattern.compile("(RTX|GTX|RX|DDR|LPDDR|GDDR|PCIE|USB|WIFI|WI-FI)[0-9-].*"),
            // Hệ điều hành, thế hệ, chuẩn kết nối: chung cho nhiều model.
            Pattern.compile("(WIN|WINDOWS|GEN|HDMI|SATA|NVME)[0-9-].*"));

    private ModelCodes() {}

    /** Mã máy trong tên: dài từ 5 ký tự, có ít nhất 2 chữ cái và 2 chữ số, không phải thông số. */
    static Set<String> of(String name) {
        Set<String> codes = new LinkedHashSet<>();
        for (String token : SEPARATORS.split(name.toUpperCase(Locale.ROOT))) {
            if (token.length() < 5 || !TOKEN.matcher(token).matches()) continue;
            long letters = token.chars().filter(Character::isLetter).count();
            long digits = token.chars().filter(Character::isDigit).count();
            if (letters < 2 || digits < 2) continue;
            if (NOT_MODEL.stream().anyMatch(p -> p.matcher(token).matches())) continue;
            codes.add(token);
        }
        return codes;
    }

    /**
     * Các model (từ 2 sản phẩm trở lên) ghép được bằng mã máy riêng; sản phẩm không ghép được thì bỏ ra ngoài. Sản phẩm
     * không còn nhà bán nào hiển thị (nhà bán bị tắt) không có bằng chứng để ghép nên không tham gia.
     */
    static List<List<Long>> sameModel(List<Item> all) {
        List<Item> items =
                all.stream().filter(item -> item.retailers().length > 0).toList();
        Map<Long, Set<String>> codes = new LinkedHashMap<>();
        for (Item item : items) codes.put(item.key(), of(item.name()));
        // Mã xuất hiện ở hai sản phẩm của cùng một nhà bán không phân biệt được model (ví dụ "AN16S").
        Map<String, Map<Long, Integer>> perRetailer = new HashMap<>();
        for (Item item : items)
            for (String code : codes.get(item.key()))
                for (long retailer : item.retailers())
                    perRetailer.computeIfAbsent(code, c -> new HashMap<>()).merge(retailer, 1, Integer::sum);
        Map<String, List<Long>> byCode = new LinkedHashMap<>();
        for (Item item : items)
            for (String code : codes.get(item.key()))
                if (perRetailer.get(code).values().stream().allMatch(n -> n == 1))
                    byCode.computeIfAbsent(code, c -> new ArrayList<>()).add(item.key());
        // Hợp các sản phẩm có chung mã (union-find nhỏ trên khóa sản phẩm).
        Map<Long, Long> parent = new HashMap<>();
        for (Item item : items) parent.put(item.key(), item.key());
        for (List<Long> keys : byCode.values())
            for (int i = 1; i < keys.size(); i++) parent.put(root(parent, keys.get(i)), root(parent, keys.get(0)));
        Map<Long, List<Long>> parts = new LinkedHashMap<>();
        for (Item item : items)
            parts.computeIfAbsent(root(parent, item.key()), r -> new ArrayList<>())
                    .add(item.key());
        return parts.values().stream().filter(part -> part.size() > 1).toList();
    }

    private static long root(Map<Long, Long> parent, long key) {
        long r = key;
        while (parent.get(r) != r) r = parent.get(r);
        return r;
    }
}
