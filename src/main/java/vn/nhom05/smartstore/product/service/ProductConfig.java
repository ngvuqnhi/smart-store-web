package vn.nhom05.smartstore.product.service;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import vn.nhom05.smartstore.common.Formats;

/**
 * Cấu hình đọc từ thông số hoặc tên sản phẩm; giá trị không chắc chắn để null. {@code caseMm} là cỡ mặt đồng hồ,
 * {@code color} là cụm màu đã bỏ dấu ("tim oai huong").
 */
record ProductConfig(
        Integer ramGb, Integer storageGb, String cpu, Double screenInch, String network, Integer caseMm, String color) {
    static final ProductConfig UNKNOWN = new ProductConfig(null, null, null);
    static final String WIFI = "Wi-Fi";

    /** Nhãn cấu hình trên thẻ sản phẩm: "RAM 16 GB · Lưu trữ 512 GB"; rỗng khi chưa đọc được. */
    String label() {
        List<String> parts = new ArrayList<>();
        if (ramGb != null) parts.add("RAM " + ramGb + " GB");
        if (storageGb != null) parts.add("Lưu trữ " + Formats.capacity(storageGb));
        return String.join(" · ", parts);
    }

    static final Pattern SCREEN = Pattern.compile(
            "(?<![\\w.,])(\\d{1,3}(?:[.,]\\d{1,2})?)(?:\\s*-?\\s*inch(?:es)?\\b|\\s*(?:\"|”|″|'')|in\\b)");
    static final Pattern NETWORK = Pattern.compile("(?<![\\d.])\\b(5g|4g|lte|cellular|wi-?fi)\\b");
    /** Cỡ mặt đồng hồ "46mm"; "44/45/46/49mm" của dây đeo là nhiều cỡ nên không khớp. */
    static final Pattern CASE_SIZE = Pattern.compile("(?<![\\d/.])(\\d{2})\\s?mm\\b(?!\\s*/)");

    private static final Pattern WATCH = Pattern.compile("\\b(?:watch|smartwatch|dong ho)\\b");
    /** Từ đầu cụm phải là màu gốc; các từ sau chỉ được là sắc độ, tên màu ("Xanh da trời", "Tím oải hương"). */
    private static final Set<String> COLOR_BASE = Set.of(
            "den",
            "trang",
            "xanh",
            "hong",
            "vang",
            "bac",
            "xam",
            "tim",
            "do",
            "cam",
            "nau",
            "be",
            "ghi",
            "black",
            "white",
            "blue",
            "pink",
            "gold",
            "silver",
            "gray",
            "grey",
            "purple",
            "red",
            "green",
            "orange",
            "yellow",
            "graphite",
            "midnight",
            "starlight",
            "titan",
            "titanium",
            "navy",
            "beige",
            "cream",
            "brown",
            "lavender",
            "mint",
            "violet",
            "rose");

    private static final Set<String> COLOR_WORDS = Set.of(
            "duong",
            "da",
            "troi",
            "la",
            "bac",
            "ha",
            "oai",
            "huong",
            "navy",
            "nhat",
            "dam",
            "cobalt",
            "sky",
            "cream",
            "dao",
            "kem",
            "denim",
            "than",
            "reu",
            "ngoc",
            "burgundy",
            "chanh",
            "lavender",
            "o-liu",
            "lam",
            "biec",
            "lilac",
            "mint",
            "frost",
            "fuchsia",
            "anthracite",
            "mallard",
            "luu",
            "ly",
            "sa",
            "mac",
            "tu",
            "nhien",
            "jet",
            "space",
            "light",
            "dark",
            "dong");
    private static final Pattern COLOR_SLOT = Pattern.compile("\\s[-–]\\s|[()/|,]");
    private static final Pattern COLOR_MARK = Pattern.compile("\\bmau\\s+");
    /** Có \p{M}: vài nhà bán lưu tên dạng tách dấu (NFD), dấu là ký tự riêng nằm trong chữ. */
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{M}\\p{N}]+(?:-[\\p{L}\\p{M}\\p{N}]+)*");

    /** "6Gb/s", "12Gbps" là tốc độ truyền, không phải dung lượng. */
    private static final Pattern NUMBER = Pattern.compile("(?<![\\d.x])(\\d{1,4}(?:\\.\\d)?)(gb|tb)(?!\\d|/s|ps)");

    private static final Pattern RAM_MARKED = Pattern.compile(
            "(?:\\bram|\\blpddr\\d?x?|\\bddr\\d?)\\s*:?\\s*(\\d{1,3})gb|(?<![\\d.x])(\\d{1,3})gb\\s*(?:ram|lpddr|ddr)");
    private static final Pattern STORAGE_MARKED = Pattern.compile(
            "(?<![\\d.x])(\\d{2,4}gb|\\d(?:\\.\\d)?tb)\\s*(?:ssd|hdd|emmc|nvme|pcie|ufs|m\\.2)|(?<![\\d.x])(\\d(?:\\.\\d)?tb)");
    private static final Pattern GPU_MEMORY = Pattern.compile(
            "(?:rtx|gtx|quadro|radeon|\\barc|\\bmx|\\brx)\\s*[a-z]*\\s*\\d{3,4}[a-z]*(?:\\s*(?:ti|super|xt))?\\s*\\d{1,2}gb|\\d{1,2}gb\\s*(?:gddr|vram)");
    /** Thanh RAM bán lẻ: "RAM PC Corsair 64GB (2 x 32GB) DDR5"; dung lượng là RAM, không có lưu trữ. */
    private static final Pattern RAM_MODULE = Pattern.compile("^(?:kit\\s+|bo nho\\s+)?ram\\b");
    /** Bộ nhiều thanh "2 x 32GB", "2x16GB": tổng dung lượng là số thanh nhân dung lượng mỗi thanh. */
    private static final Pattern KIT = Pattern.compile("(?<![\\d.])(\\d)\\s*x\\s*(\\d{1,3})gb");
    /** Dung lượng nâng cấp tối đa ("hỗ trợ tối đa 64GB", "Up to 4TB") không phải dung lượng đang có. */
    private static final Pattern UPGRADE_LIMIT = Pattern.compile(
            "(?:toi da|max(?:imum)?|up to|len (?:den|toi))\\s*:?\\s*(?:\\d\\s*x\\s*)?\\d{1,4}(?:\\.\\d)?(?:gb|tb)");

    private static final Pattern BARE_ITEM = Pattern.compile("^(\\d{1,4})(gb|gd\\d|g|tb)$");
    private static final Pattern COMPUTER = Pattern.compile(
            "\\b(?:may tinh(?! bang)|pc|laptop|macbook|imac|mac mini|mac studio|workstation|server|may chu)\\b");

    private static final List<Pattern> CPU = List.of(
            Pattern.compile("(?<![\\w-])(?:core\\s*)?i([3579])[\\s-]?(\\d{4,5}[a-z]{0,2})\\b"),
            Pattern.compile("\\b(?:core\\s*)?ultra\\s*([579])[\\s-]*(\\d{3}[a-z]{0,2})\\b"),
            Pattern.compile("\\bcore\\s*([357])[\\s-]*(\\d{3}[a-z]{0,2})\\b"),
            Pattern.compile("\\bryzen\\s*ai\\s*([579])\\s*(?:hx\\s*)?(\\d{3}[a-z]{0,2})\\b"),
            Pattern.compile("\\b(?:ryzen|r)\\s*([3579])\\s*(?:ai\\s*)?(?:pro\\s*)?(\\d{3,4}(?:x3d|[a-z]{0,3}))\\b"));
    private static final String[] CPU_PREFIX = {"i", "ultra", "core", "rai", "r"};
    private static final Pattern CPU_CODE = Pattern.compile("(i|ultra|core|rai|r)(\\d)-(.+)");
    private static final Pattern MAC = Pattern.compile(
            "^(?:(?:laptop|may tinh(?: xach tay| de ban| all in one)?|pc(?: dong bo)?|apple)\\s+)*(?:macbook|imac|mac\\s*mini|mac\\s*studio|mac\\s*pro)\\b");
    private static final Pattern APPLE_CHIP = Pattern.compile("\\bm([1-9][0-9]?)(?:\\s+(pro|max|ultra))?\\b");

    ProductConfig(Integer ramGb, Integer storageGb, String cpu) {
        this(ramGb, storageGb, cpu, null, null);
    }

    ProductConfig(Integer ramGb, Integer storageGb, String cpu, Double screenInch, String network) {
        this(ramGb, storageGb, cpu, screenInch, network, null, null);
    }

    static ProductConfig of(String compactName, Map<String, String> specs) {
        Integer ram = fromSpec(specs.get("ram"), true);
        Integer storage = fromSpec(specs.get("storage"), false);
        String name = GPU_MEMORY.matcher(compactName).replaceAll(" ");
        if (RAM_MODULE.matcher(name).find()) {
            // Tên thanh RAM ghi tổng và cách chia thanh: "64GB (2 x 32GB)" là 64 GB RAM, không phải RAM 32 + lưu trữ
            // 64.
            if (ram == null) {
                Matcher kit = KIT.matcher(name);
                ram = kit.find()
                        ? Integer.valueOf(Integer.parseInt(kit.group(1)) * Integer.parseInt(kit.group(2)))
                        : numbers(name).stream().findFirst().orElse(null);
            }
            return new ProductConfig(ram, null, null, null, null, null, color(compactName));
        }
        if (ram == null) ram = single(marked(RAM_MARKED, name));
        if (storage == null) storage = single(marked(STORAGE_MARKED, name));
        if (ram == null || storage == null) {
            List<Integer> bare = configurationList(name);
            // Một dung lượng lẻ từ 64 GB ("USB DTXS/128GB", "iPad Mini (128Gb/ Midnight)") là bộ nhớ lưu trữ; ở máy
            // tính ("PC (Core Ultra 9 285K/Z890/64GB/RTX 5090)") vẫn là RAM.
            boolean lone = bare.size() == 1
                    && bare.getFirst() >= 64
                    && !COMPUTER.matcher(name).find();
            if (ram == null && !bare.isEmpty() && bare.getFirst() <= 128 && !lone) ram = bare.getFirst();
            if (storage == null && bare.size() > 1 && bare.get(1) >= 64) storage = bare.get(1);
            if (storage == null && lone) storage = bare.getFirst();
            if (bare.isEmpty()) {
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
                } else if (ram == null) {
                    // "16GB 512GB SSD": ổ cứng đã rõ nhờ chữ SSD, dung lượng nhỏ còn lại là RAM.
                    values.remove(storage);
                    if (values.size() == 1 && values.getFirst() <= 128) ram = values.getFirst();
                }
            }
        }
        return new ProductConfig(
                ram,
                storage,
                cpu(compactName),
                screen(compactName),
                network(compactName),
                caseSize(compactName),
                color(compactName));
    }

    boolean known() {
        return ramGb != null || storageGb != null || cpu != null;
    }

    boolean conflictsWith(ProductConfig other) {
        return differs(ramGb, other.ramGb) || differs(storageGb, other.storageGb) || differs(cpu, other.cpu);
    }

    /** Khác màn hình, kết nối hoặc cỡ mặt đồng hồ là hai sản phẩm khác giá, không gộp chung một thẻ so giá. */
    boolean conflictsInScreenOrNetwork(ProductConfig other) {
        return (screenInch != null && other.screenInch != null && !sameScreen(screenInch, other.screenInch))
                || differs(network, other.network)
                || differs(caseMm, other.caseMm);
    }

    /** Hai nhà bán ghi cùng một màn hình: số tròn với số lẻ lệch dưới 0.6 inch (24 và 23.8), hai số lẻ lệch 0.1 inch. */
    static boolean sameScreen(double a, double b) {
        double gap = Math.abs(a - b);
        return gap <= 0.1 + 1e-9 || ((a == Math.rint(a) || b == Math.rint(b)) && gap <= 0.6 + 1e-9);
    }

    /** Tên CPU để hiển thị: i5-14400 → Core i5-14400, ultra5-225h → Core Ultra 5 225H, rai9-465 → Ryzen AI 9 465. */
    static String cpuLabel(String cpu) {
        if (cpu == null) return null;
        if (cpu.startsWith("apple-"))
            return "Apple "
                    + Arrays.stream(cpu.substring(6).split("-"))
                            .map(part -> part.substring(0, 1).toUpperCase(Locale.ROOT) + part.substring(1))
                            .collect(Collectors.joining(" "));
        Matcher m = CPU_CODE.matcher(cpu);
        if (!m.matches()) return cpu.toUpperCase(Locale.ROOT);
        String model = m.group(3).toUpperCase(Locale.ROOT);
        return switch (m.group(1)) {
            case "i" -> "Core i" + m.group(2) + "-" + model;
            case "ultra" -> "Core Ultra " + m.group(2) + " " + model;
            case "core" -> "Core " + m.group(2) + " " + model;
            case "rai" -> "Ryzen AI " + m.group(2) + " " + model;
            default -> "Ryzen " + m.group(2) + " " + model;
        };
    }

    static String inches(double value) {
        return value == Math.rint(value)
                ? Long.toString((long) value)
                : BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    ProductConfig merge(ProductConfig other) {
        return new ProductConfig(
                ramGb != null ? ramGb : other.ramGb,
                storageGb != null ? storageGb : other.storageGb,
                cpu != null ? cpu : other.cpu);
    }

    private int knownCount() {
        return (ramGb == null ? 0 : 1) + (storageGb == null ? 0 : 1) + (cpu == null ? 0 : 1);
    }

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

    /**
     * Dung lượng đầu tiên của mỗi dòng thông số, bỏ phần "tối đa"/"up to". RAM ghi dạng bộ ("Corsair 2 x 64GB
     * DDR5") lấy tổng các thanh.
     */
    private static Integer fromSpec(String joined, boolean ram) {
        if (joined == null || joined.isBlank()) return null;
        Set<Integer> values = new LinkedHashSet<>();
        for (String line : joined.split("\\s*\\|\\s*")) {
            String current = UPGRADE_LIMIT.matcher(line).replaceAll(" ");
            Matcher m = NUMBER.matcher(current);
            boolean number = m.find();
            Matcher kit = KIT.matcher(current);
            if (ram && kit.find() && (!number || kit.start() < m.start()))
                values.add(Integer.parseInt(kit.group(1)) * Integer.parseInt(kit.group(2)));
            else if (number) values.add(gb(m.group(1), m.group(2)));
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

    /**
     * Dãy dung lượng ngăn bằng "/": "(i5/ 16GB/ 512GB)". Dung lượng dính chữ ở hai đầu dãy cũng tính khi ngay cạnh
     * một dung lượng khác: "Galaxy A07 4GB/128GB", "/ 16GB / 256GB Chính hãng"; "iPhone 16 128GB/ Xanh" thì không.
     */
    private static List<Integer> configurationList(String name) {
        List<Integer> values = new ArrayList<>();
        if (!name.contains("/")) return values;
        String[] items = name.split("[/()]");
        Integer[] whole = new Integer[items.length];
        for (int i = 0; i < items.length; i++) whole[i] = bareItem(items[i].trim());
        boolean previous = false;
        for (int i = 0; i < items.length; i++) {
            Integer value = whole[i];
            String[] words = items[i].trim().split("\\s+");
            if (value == null && i + 1 < items.length && whole[i + 1] != null)
                value = bareItem(words[words.length - 1]);
            if (value == null && previous) value = bareItem(words[0]);
            previous = value != null;
            if (value != null) values.add(value);
        }
        return values;
    }

    /** "16GB", "16GD5" (RAM DDR5), "512G", "1TB"; "4G", "5G" là mạng di động. */
    private static Integer bareItem(String item) {
        Matcher m = BARE_ITEM.matcher(item);
        if (!m.matches() || (m.group(2).equals("g") && Integer.parseInt(m.group(1)) < 8)) return null;
        int value = Integer.parseInt(m.group(1));
        return m.group(2).equals("tb") ? value * 1024 : value;
    }

    private static List<Integer> numbers(String name) {
        List<Integer> values = new ArrayList<>();
        Matcher m = NUMBER.matcher(name);
        while (m.find()) values.add(gb(m.group(1), m.group(2)));
        return values;
    }

    /** Khoảng cỡ ("Từ 6.7" đến < 7"") hay hai màn hình ("Trong 7.6 inches - Ngoài 5.4 inches") thì bỏ trống. */
    private static final Pattern SCREEN_RANGE = Pattern.compile("\\b(?:tu|den|duoi|tren|khoang|trong|ngoai)\\b|[<>]");

    static Double screenOfSpec(String compactSpec) {
        if (compactSpec == null
                || compactSpec.isBlank()
                || SCREEN_RANGE.matcher(compactSpec).find()) return null;
        return screen(compactSpec);
    }

    private static Double screen(String name) {
        List<Double> values = new ArrayList<>();
        Matcher m = SCREEN.matcher(name);
        while (m.find()) {
            double value = Double.parseDouble(m.group(1).replace(',', '.'));
            if (value >= 1 && value <= 300) values.add(value);
        }
        if (values.isEmpty() || !values.stream().allMatch(v -> sameScreen(v, values.getFirst()))) return null;
        return values.stream()
                .max(Comparator.comparingInt(v -> inches(v).length()))
                .orElseThrow();
    }

    private static String network(String name) {
        Set<String> cellular = new LinkedHashSet<>();
        boolean wifi = false;
        Matcher m = NETWORK.matcher(name);
        while (m.find())
            switch (m.group(1)) {
                case "5g" -> cellular.add("5G");
                case "4g", "lte" -> cellular.add("4G");
                case "cellular" -> cellular.add("Cellular");
                default -> wifi = true;
            }
        if (cellular.size() == 1) return cellular.iterator().next();
        return cellular.isEmpty() && wifi ? WIFI : null;
    }

    private static Integer caseSize(String name) {
        if (!WATCH.matcher(name).find()) return null;
        Set<Integer> values = new LinkedHashSet<>();
        Matcher m = CASE_SIZE.matcher(name);
        while (m.find()) {
            int value = Integer.parseInt(m.group(1));
            if (value >= 38 && value <= 52) values.add(value);
        }
        return single(values);
    }

    /**
     * Màu chỉ đọc ở chỗ nhà bán hay ghi màu: trong ngoặc, sau " - ", sau "/", hoặc sau chữ "màu". Tên ghi hai màu
     * khác nhau (bộ phím "Đen /Xanh/") thì bỏ trống.
     */
    static String color(String compactName) {
        Set<String> found = new LinkedHashSet<>();
        for (String part : COLOR_SLOT.split(compactName)) {
            String phrase = colorPhrase(part.trim().replaceFirst("^mau\\s+", "").split("\\s+"));
            if (phrase != null) found.add(phrase);
        }
        Matcher m = COLOR_MARK.matcher(compactName);
        while (m.find()) {
            String[] words = compactName.substring(m.end()).split("[\\s()/|,]+");
            int n = 0;
            while (n < Math.min(words.length, 4) && (COLOR_BASE.contains(words[n]) || COLOR_WORDS.contains(words[n])))
                n++;
            String phrase = colorPhrase(Arrays.copyOf(words, n));
            if (phrase != null) found.add(phrase);
        }
        return found.size() == 1 ? found.iterator().next() : null;
    }

    private static String colorPhrase(String[] words) {
        if (words.length == 0 || words.length > 4 || !COLOR_BASE.contains(words[0])) return null;
        for (String word : words) if (!COLOR_BASE.contains(word) && !COLOR_WORDS.contains(word)) return null;
        return String.join(" ", words);
    }

    /** Màu như nhà bán ghi, còn dấu: tìm lại cụm màu trong tên gốc, lấy chỗ ghi cuối cùng. */
    static String colorLabel(String name, String color) {
        if (color == null) return null;
        List<String> words = new ArrayList<>();
        Matcher m = WORD.matcher(name);
        while (m.find()) words.add(m.group());
        int size = color.split(" ").length;
        for (int i = words.size() - size; i >= 0; i--) {
            List<String> window = words.subList(i, i + size);
            if (SpecMatch.compact(String.join(" ", window)).equals(color))
                return capitalized(Normalizer.normalize(String.join(" ", window), Normalizer.Form.NFC));
        }
        return capitalized(color);
    }

    private static String capitalized(String text) {
        String lower = text.equals(text.toUpperCase(Locale.ROOT)) ? text.toLowerCase(Locale.ROOT) : text;
        return lower.substring(0, 1).toUpperCase(Locale.ROOT) + lower.substring(1);
    }

    static String cpuOf(String text) {
        return text == null ? null : cpu(SpecMatch.compact(text));
    }

    private static String cpu(String name) {
        Set<String> found = new LinkedHashSet<>();
        if (MAC.matcher(name).find()) {
            Matcher apple = APPLE_CHIP.matcher(name);
            while (apple.find())
                found.add("apple-m" + apple.group(1) + (apple.group(2) == null ? "" : "-" + apple.group(2)));
        }
        for (int i = 0; i < CPU.size(); i++) {
            Matcher m = CPU.get(i).matcher(name);
            while (m.find()) found.add(CPU_PREFIX[i] + m.group(1) + "-" + m.group(2));
        }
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
