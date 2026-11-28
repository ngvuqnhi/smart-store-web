package vn.nhom05.smartstore.product.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cấu hình của một tin đăng: RAM và ổ cứng/bộ nhớ trong tính bằng GB (1TB = 1024), CPU dạng chuẩn hóa (i5-1235u,
 * ultra7-255u, r5-3500u). RAM và ổ cứng lấy từ thông số của pipeline, thiếu thì đọc tên; CPU chỉ đọc tên vì thông số CPU
 * mỗi nhà bán ghi một kiểu ("Mã CPU" chỉ có 10105). Giá trị không chắc chắn để null: hai tin chỉ khác cấu hình khi cùng
 * biết một thuộc tính mà giá trị khác nhau. Dùng để chỉ so giá các tin cùng cấu hình và để lọc đề xuất.
 */
record ProductConfig(Integer ramGb, Integer storageGb, String cpu) {
    static final ProductConfig UNKNOWN = new ProductConfig(null, null, null);

    private static final Pattern NUMBER = Pattern.compile("(?<![\\d.x])(\\d{1,4}(?:\\.\\d)?)(gb|tb)(?!\\d)");
    private static final Pattern RAM_MARKED = Pattern.compile(
            "(?:\\bram|\\blpddr\\d?x?|\\bddr\\d?)\\s*:?\\s*(\\d{1,3})gb|(?<![\\d.x])(\\d{1,3})gb\\s*(?:ram|lpddr|ddr)");
    private static final Pattern STORAGE_MARKED = Pattern.compile(
            "(?<![\\d.x])(\\d{2,4}gb|\\d(?:\\.\\d)?tb)\\s*(?:ssd|hdd|emmc|nvme|pcie|ufs|m\\.2)|(?<![\\d.x])(\\d(?:\\.\\d)?tb)");
    /** Bộ nhớ card đồ họa (RTX 3050 6GB) không phải RAM hay ổ cứng. */
    private static final Pattern GPU_MEMORY = Pattern.compile(
            "(?:rtx|gtx|quadro|radeon|\\barc|\\bmx|\\brx)\\s*[a-z]*\\s*\\d{3,4}[a-z]*(?:\\s*(?:ti|super|xt))?\\s*\\d{1,2}gb|\\d{1,2}gb\\s*(?:gddr|vram)");
    /** Dãy cấu hình kiểu "(i5 1235u/ 16gb/ 512gb ssd/ ...)": mục chỉ gồm dung lượng thì mục đầu là RAM, mục sau là ổ cứng. */
    private static final Pattern BARE_ITEM = Pattern.compile("^(\\d{1,4})gb$");

    private static final List<Pattern> CPU = List.of(
            Pattern.compile("\\b(?:core\\s*)?i([3579])[\\s-]?(\\d{4,5}[a-z]{0,2})\\b"),
            Pattern.compile("\\b(?:core\\s*)?ultra\\s*([579])\\s*(\\d{3}[a-z]{0,2})\\b"),
            Pattern.compile("\\bcore\\s*([357])\\s*(\\d{3}[a-z]{0,2})\\b"),
            Pattern.compile("\\bryzen\\s*ai\\s*([579])\\s*(?:hx\\s*)?(\\d{3}[a-z]{0,2})\\b"),
            Pattern.compile("\\b(?:ryzen|r)\\s*([3579])\\s*(?:ai\\s*)?(?:pro\\s*)?(\\d{3,4}[a-z]{0,3})\\b"));
    private static final String[] CPU_PREFIX = {"i", "ultra", "core", "rai", "r"};

    /**
     * specs: thông số đã qua {@link SpecMatch#compact}, theo bộ lọc ("ram", "storage"), nhiều dòng nối bằng " | ".
     * compactName: tên đã qua {@link SpecMatch#compact}.
     */
    static ProductConfig of(String compactName, Map<String, String> specs) {
        Integer ram = fromSpec(specs.get("ram"));
        Integer storage = fromSpec(specs.get("storage"));
        String name = GPU_MEMORY.matcher(compactName).replaceAll(" ");
        if (ram == null) ram = single(marked(RAM_MARKED, name));
        if (storage == null) storage = single(marked(STORAGE_MARKED, name));
        if (ram == null || storage == null) {
            List<Integer> bare = configurationList(name);
            if (ram == null && !bare.isEmpty() && bare.getFirst() <= 128) ram = bare.getFirst();
            if (storage == null && bare.size() > 1 && bare.get(1) >= 64) storage = bare.get(1);
            if (bare.isEmpty()) {
                // Không có dãy cấu hình (điện thoại "8GB 256GB", "iPhone 15 128GB"): hai dung lượng thì nhỏ là RAM, lớn
                // là
                // bộ nhớ trong; một dung lượng từ 64GB là bộ nhớ trong; còn lại (thẻ nhớ 32GB) không đoán.
                List<Integer> values = new ArrayList<>(new LinkedHashSet<>(numbers(name)));
                values.sort(Comparator.naturalOrder());
                if (ram == null && storage == null) {
                    if (values.size() == 2) {
                        ram = values.get(0);
                        storage = values.get(1);
                    } else if (values.size() == 1 && values.getFirst() >= 64) storage = values.getFirst();
                } else if (storage == null) {
                    values.remove(ram);
                    if (values.size() == 1 && values.getFirst() >= 64) storage = values.getFirst();
                }
            }
        }
        return new ProductConfig(ram, storage, cpu(compactName));
    }

    boolean known() {
        return ramGb != null || storageGb != null || cpu != null;
    }

    /** Cùng biết một thuộc tính mà giá trị khác nhau. */
    boolean conflictsWith(ProductConfig other) {
        return differs(ramGb, other.ramGb) || differs(storageGb, other.storageGb) || differs(cpu, other.cpu);
    }

    private ProductConfig merge(ProductConfig other) {
        return new ProductConfig(
                ramGb != null ? ramGb : other.ramGb,
                storageGb != null ? storageGb : other.storageGb,
                cpu != null ? cpu : other.cpu);
    }

    private int knownCount() {
        return (ramGb == null ? 0 : 1) + (storageGb == null ? 0 : 1) + (cpu == null ? 0 : 1);
    }

    /**
     * Chia các tin của một nhóm model thành các phần cùng cấu hình. Nhóm không có mâu thuẫn trả nguyên một phần (giữ cách
     * gom của pipeline). Có mâu thuẫn thì mỗi cấu hình một phần; tin không rõ cấu hình hoặc hợp với nhiều cấu hình bị bỏ ra
     * ngoài để không mượn nhầm giá hay thông số của cấu hình khác.
     */
    static <T> List<List<T>> partition(List<T> items, Function<T, ProductConfig> configOf) {
        record Part<T>(List<T> items, ProductConfig[] signature) {}
        List<Part<T>> parts = new ArrayList<>();
        List<T> unknown = new ArrayList<>();
        List<T> sorted = new ArrayList<>(items);
        sorted.sort(
                Comparator.comparingInt((T t) -> configOf.apply(t).knownCount()).reversed());
        boolean ambiguous = false;
        for (T item : sorted) {
            ProductConfig config = configOf.apply(item);
            if (!config.known()) {
                unknown.add(item);
                continue;
            }
            List<Part<T>> fits = parts.stream()
                    .filter(p -> !p.signature()[0].conflictsWith(config))
                    .toList();
            if (fits.isEmpty()) {
                List<T> members = new ArrayList<>();
                members.add(item);
                parts.add(new Part<>(members, new ProductConfig[] {config}));
            } else if (fits.size() == 1) {
                fits.getFirst().items().add(item);
                fits.getFirst().signature()[0] = fits.getFirst().signature()[0].merge(config);
            } else ambiguous = true;
        }
        if (parts.size() <= 1 && !ambiguous) return List.of(items);
        return parts.stream().map(Part::items).toList();
    }

    private static boolean differs(Object a, Object b) {
        return a != null && b != null && !a.equals(b);
    }

    /** Dung lượng đầu tiên của từng dòng thông số ("16gb ddr5 (2x8gb)" là 16); các dòng phải cùng một giá trị. */
    private static Integer fromSpec(String joined) {
        if (joined == null || joined.isBlank()) return null;
        Set<Integer> values = new LinkedHashSet<>();
        for (String line : joined.split("\\s*\\|\\s*")) {
            Matcher m = NUMBER.matcher(line);
            if (m.find()) values.add(gb(m.group(1), m.group(2)));
        }
        return single(values);
    }

    private static Set<Integer> marked(Pattern pattern, String name) {
        Set<Integer> values = new LinkedHashSet<>();
        Matcher m = pattern.matcher(name);
        while (m.find()) {
            String value = m.group(1) != null ? m.group(1) : m.group(2);
            Matcher n = NUMBER.matcher(value.endsWith("b") ? value : value + "gb");
            if (n.find()) values.add(gb(n.group(1), n.group(2)));
        }
        return values;
    }

    /** Các mục chỉ gồm dung lượng trong dãy cấu hình ngăn bằng "/". */
    private static List<Integer> configurationList(String name) {
        List<Integer> values = new ArrayList<>();
        if (!name.contains("/")) return values;
        for (String item : name.split("[/()]")) {
            Matcher m = BARE_ITEM.matcher(item.trim());
            if (m.matches()) values.add(Integer.parseInt(m.group(1)));
        }
        return values;
    }

    private static List<Integer> numbers(String name) {
        List<Integer> values = new ArrayList<>();
        Matcher m = NUMBER.matcher(name);
        while (m.find()) values.add(gb(m.group(1), m.group(2)));
        return values;
    }

    private static String cpu(String name) {
        Set<String> found = new LinkedHashSet<>();
        for (int i = 0; i < CPU.size(); i++) {
            Matcher m = CPU.get(i).matcher(name);
            while (m.find()) found.add(CPU_PREFIX[i] + m.group(1) + "-" + m.group(2));
        }
        // Tên có nhiều CPU (bộ PC nhiều lựa chọn) thì không đoán.
        return found.size() == 1 ? found.iterator().next() : null;
    }

    private static Integer single(Set<Integer> values) {
        return values.size() == 1 ? values.iterator().next() : null;
    }

    private static int gb(String number, String unit) {
        double value = Double.parseDouble(number);
        return (int) Math.round(unit.equals("tb") ? value * 1024 : value);
    }
}
