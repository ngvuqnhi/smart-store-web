package vn.nhom05.smartstore.product.service;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import vn.nhom05.smartstore.common.Formats;

/**
 * Thuộc tính dùng cho bộ lọc theo danh mục, đọc từ tên sản phẩm và cấu hình đã có. Mỗi thuộc tính là một mã ngắn
 * (ví dụ {@code resolution=4k}, {@code refresh=144}); không chắc chắn thì bỏ trống.
 */
final class ProductTraits {
    static final String TYPE = "type";
    static final String RAM = "ram";
    static final String STORAGE = "storage";
    static final String CPU = "cpu";
    static final String CPU_LINE = "cpuLine";
    static final String GPU = "gpu";
    static final String SCREEN = "screen";
    static final String RESOLUTION = "resolution";
    static final String REFRESH = "refresh";
    static final String PANEL = "panel";
    static final String NETWORK = "network";
    static final String CONNECTION = "connection";
    static final String RAM_TYPE = "ramType";
    static final String CHIPSET = "chipset";
    static final String WATT = "watt";
    static final String COOLER = "cooler";
    static final String FORM_FACTOR = "formFactor";
    static final String WIFI = "wifi";
    static final String PRINT_TECH = "printTech";
    static final String VRAM = "vram";
    static final String WATCH_SIZE = "watchSize";

    record Kind(String code, String label, Pattern start) {}

    record Rule(String code, Pattern pattern) {}

    /**
     * Loại sản phẩm nhận theo cụm từ đầu tên (cho phép tối đa hai từ đứng trước, như "Combo", "Thiết bị ghi hình").
     * Cụm xuất hiện sớm nhất trong tên thắng: "Ốp lưng điện thoại" là ốp lưng.
     */
    static final List<Kind> KINDS = List.of(
            kind("laptop", "Laptop", "laptop|macbook|may tinh xach tay|notebook|surface"),
            kind("dien-thoai", "Điện thoại", "dien thoai|iphone|smartphone"),
            kind("may-tinh-bang", "Máy tính bảng", "may tinh bang|ipad|tablet|galaxy tab|may doc sach"),
            kind(
                    "pc",
                    "Máy tính để bàn",
                    "pc|may tinh de ban|may tinh all in one|may tinh aio|all in one|mini pc|may tinh mini|may tinh bo"
                            + "|mac mini|mac studio|imac|may tram|workstation|may chu|server|may tinh"),
            kind("man-hinh", "Màn hình", "man hinh|monitor|studio display"),
            kind("tivi", "Tivi", "smart tivi|google tivi|android tivi|tivi|smart tv|google tv|tv|smart display"),
            kind("may-chieu", "Máy chiếu", "may chieu"),
            kind("man-chieu", "Màn chiếu", "man chieu"),
            kind("but-trinh-chieu", "Bút trình chiếu", "but trinh chieu"),
            kind(
                    "gia-treo",
                    "Giá treo, giá đỡ",
                    "gia treo|gia do|gia ke|khung treo|chan de|ke de|ke chan|arm man hinh|tay treo"),
            kind("op-lung", "Ốp lưng", "op lung|op"),
            kind(
                    "dan-man-hinh",
                    "Dán màn hình, cường lực",
                    "dan kinh|dan man|dan cuong|dan camera|dan lung|kinh cuong luc|mieng dan|cuong luc"),
            kind("bao-da", "Bao da", "bao da"),
            kind("tai-nghe", "Tai nghe", "tai nghe|headphone|earbuds|airpods"),
            kind("loa", "Loa", "loa"),
            kind("micro", "Micro", "micro|microphone"),
            kind("amply", "Amply, đầu đĩa", "amply|dau dia|dau quay dia"),
            kind("ban-phim", "Bàn phím", "ban phim|keyboard|keycap"),
            kind("lot-chuot", "Lót chuột", "mieng lot chuot|tam lot chuot|lot chuot|ban di"),
            kind("chuot", "Chuột", "chuot|mouse|trackpad"),
            kind("pin-du-phong", "Pin sạc dự phòng", "pin sac|pin du phong|sac du phong"),
            kind(
                    "cu-sac",
                    "Củ sạc, đế sạc",
                    "cu sac|sac nhanh|bo sac|adapter|sac khong day|de sac|tram sac|bo tiep hop nguon"),
            kind("cap", "Cáp, dây sạc", "cap|day cap|day sac"),
            kind("vali", "Vali", "vali"),
            kind("balo-tui", "Balo, túi", "balo|ba lo|tui|vi da"),
            kind("dich-vu", "Gói dịch vụ, phần mềm", "applecare|goi bao hanh|dich vu|goi|phan mem|key|ban quyen|code"),
            kind("vong-deo", "Vòng đeo tay", "vong deo"),
            kind("day-deo", "Dây đeo", "day deo|day dong ho|day do|dai do"),
            kind("dong-ho", "Đồng hồ thông minh", "dong ho|apple watch|smartwatch|watch"),
            kind("dau-ghi", "Đầu ghi hình", "dau ghi"),
            kind("camera", "Camera, webcam", "camera|webcam"),
            kind("may-anh", "Máy ảnh, máy quay", "may anh|may quay"),
            kind(
                    "router-wifi",
                    "Bộ phát Wi-Fi, router",
                    "bo phat|router|bo mo rong|bo kich song|mesh|access point|usb wifi|card wifi"),
            kind("switch", "Switch", "switch"),
            kind("can-bang-tai", "Cân bằng tải", "thiet bi can bang tai|can bang tai"),
            kind("phu-kien-mang", "Cáp, card, tủ mạng", "cac mang|card mang|tu mang|thiet bi mang"),
            kind("may-in", "Máy in", "may in"),
            kind("muc-in", "Mực in, linh kiện máy in", "muc|hop muc|drum|trong may|cum trong|bang muc|nhan in|giay in"),
            kind("may-scan", "Máy scan", "may scan|may scanner"),
            kind("may-huy", "Máy hủy tài liệu", "may huy"),
            kind("may-cham-cong", "Máy chấm công", "may cham cong"),
            kind("may-photo", "Máy photocopy, fax", "may photocopy|may photo|may fax"),
            kind("ups", "Bộ lưu điện (UPS)", "bo luu dien|ups"),
            kind("nas", "Ổ lưu trữ mạng (NAS)", "thiet bi luu tru nas|nas"),
            kind("ssd", "Ổ SSD", "o cung ssd|o ssd|ssd|o cung the ran"),
            kind("hdd", "Ổ cứng HDD", "o cung|hdd"),
            kind("usb", "USB", "usb"),
            kind("the-nho", "Thẻ nhớ", "the nho"),
            kind("card-do-hoa", "Card đồ họa", "card man hinh|card do hoa|vga"),
            kind("cpu", "CPU", "cpu|bo vi xu ly"),
            kind("ram", "RAM", "ram|kit ram"),
            kind("mainboard", "Bo mạch chủ", "mainboard|bo mach chu|main"),
            kind("nguon", "Nguồn máy tính", "nguon"),
            kind("vo-case", "Vỏ máy tính", "vo case|case|vo may"),
            kind("tan-nhiet", "Tản nhiệt", "tan nhiet|tan|quat tan|keo tan"),
            kind("ghe", "Ghế", "ghe"),
            kind("ban", "Bàn", "ban gaming|ban nang|ban lam viec|ban chu|ban bet|ban chan"),
            kind("tay-cam", "Tay cầm chơi game", "tay cam|gamepad|vo lang"),
            kind("may-choi-game", "Máy chơi game", "may choi game|playstation|ps5|nintendo|xbox|steam deck"),
            kind("tu-lanh", "Tủ lạnh, tủ đông", "tu lanh|tu dong|tu mat"),
            kind("may-giat", "Máy giặt, máy sấy quần áo", "may giat|may say quan ao"),
            kind("dieu-hoa", "Máy lạnh, điều hòa", "may lanh|dieu hoa"),
            kind("noi-com", "Nồi cơm điện", "noi com"),
            kind("noi-chien", "Nồi chiên", "noi chien"),
            kind("loc-khong-khi", "Máy lọc không khí", "may loc khong khi"),
            kind("hut-am", "Máy hút ẩm, tạo ẩm", "may hut am|may tao am|may tao do am"),
            kind("loc-nuoc", "Máy lọc nước, cây nước", "may loc nuoc|loc nuoc|cay nuoc|loi loc"),
            kind("may-hut-bui", "Máy hút bụi, robot", "may hut bui|robot hut bui|robot lau"),
            kind("may-say-toc", "Máy sấy tóc", "may say toc|may say"),
            kind("may-xay", "Máy xay, máy ép", "may xay|may ep"),
            kind("lo-vi-song", "Lò vi sóng, lò nướng", "lo vi song|lo nuong"),
            kind("ban-ui", "Bàn ủi", "ban ui|ban la"),
            kind("quat", "Quạt", "quat"),
            kind("am-dun", "Ấm, bình đun", "am sieu toc|am dun|binh thuy|binh dun"),
            kind("bep", "Bếp", "bep"),
            kind("may-hut-mui", "Máy hút mùi", "may hut mui"),
            kind("may-rua-chen", "Máy rửa chén", "may rua chen|may rua bat"),
            kind("den", "Đèn", "den|bong den"),
            kind(
                    "nha-thong-minh",
                    "Thiết bị nhà thông minh",
                    "o cam|cam bien|hub|cong tac|chuong cua|khoa cua|khoa thong minh|bo dieu khien|dau bao"
                            + "|nut nhan|bo bao"));

    static final Map<String, String> KIND_LABELS = new LinkedHashMap<>();

    static {
        for (Kind k : KINDS) KIND_LABELS.putIfAbsent(k.code(), k.label());
    }

    /** Tên sản phẩm điện thoại, máy tính bảng thường bắt đầu bằng tên hãng; khi đó lấy loại theo danh mục. */
    private static final Map<String, String> CATEGORY_KIND = Map.ofEntries(
            Map.entry("Điện thoại", "dien-thoai"),
            Map.entry("Máy tính bảng", "may-tinh-bang"),
            Map.entry("Laptop", "laptop"),
            Map.entry("Máy tính để bàn", "pc"),
            Map.entry("Máy tính gaming", "pc"),
            Map.entry("Tivi", "tivi"),
            Map.entry("Màn hình", "man-hinh"),
            Map.entry("Card đồ họa", "card-do-hoa"),
            Map.entry("CPU", "cpu"),
            Map.entry("RAM", "ram"),
            Map.entry("Bo mạch chủ", "mainboard"),
            Map.entry("Nguồn máy tính", "nguon"),
            Map.entry("Vỏ máy tính", "vo-case"),
            Map.entry("Tản nhiệt CPU", "tan-nhiet"),
            Map.entry("Máy in", "may-in"),
            Map.entry("Đồ chơi công nghệ", "dong-ho"));

    private static final List<Rule> RESOLUTIONS = List.of(
            rule("8k", "(?<![\\d.,])8k\\b|7680\\s*x\\s*4320"),
            rule("5k", "(?<![\\d.,])5k\\b|5120\\s*x\\s*2880"),
            rule("4k", "(?<![\\d.,])4k\\b|\\buhd\\b|3840\\s*x\\s*2160|2160p"),
            rule("wqhd", "\\bu?wqhd\\b|3440\\s*x\\s*1440"),
            rule("2k", "(?<![\\d.,])2k\\b|\\bqhd\\b|2560\\s*x\\s*1440|1440p"),
            // "HD" dính gạch nối là một phần mã máy (ViewSonic VX2425-HD-PRO là màn Full HD), không phải độ phân giải.
            rule("fhd", "(?<![\\w-])fhd\\+?(?![\\w-])|full\\s*hd|1920\\s*x\\s*1080|1080p"),
            rule("hd", "(?<![\\w-])hd\\+?(?![\\w-])|1366\\s*x\\s*768|1280\\s*x\\s*720|720p"));
    static final Map<String, String> RESOLUTION_LABELS = labels(
            "hd",
            "HD",
            "fhd",
            "Full HD",
            "2k",
            "2K (QHD)",
            "wqhd",
            "2K siêu rộng (WQHD)",
            "4k",
            "4K",
            "5k",
            "5K",
            "8k",
            "8K");

    private static final List<Rule> PANELS = List.of(
            rule("oled", "\\b(?:qd-?)?oled\\b"),
            rule("mini-led", "\\bmini[ -]?led\\b|\\bneo qled\\b"),
            rule("qled", "\\bqled\\b|\\bqned\\b"),
            rule("nanocell", "\\bnanocell\\b"),
            rule("ips", "\\bips\\b"),
            rule("va", "\\bva\\b"),
            rule("tn", "\\btn\\b"),
            rule("led", "\\bled\\b|\\blcd\\b|crystal uhd"));
    static final Map<String, String> PANEL_LABELS = labels(
            "ips",
            "IPS",
            "va",
            "VA",
            "tn",
            "TN",
            "oled",
            "OLED",
            "mini-led",
            "Mini LED",
            "qled",
            "QLED",
            "nanocell",
            "NanoCell",
            "led",
            "LED");

    private static final List<Rule> CONNECTIONS =
            List.of(rule("khong-day", "bluetooth|khong day|wireless|\\btws\\b"), rule("co-day", "co day|\\bwired\\b"));
    static final Map<String, String> CONNECTION_LABELS = labels("khong-day", "Không dây", "co-day", "Có dây");

    private static final List<Rule> WIFIS = List.of(
            rule("wifi-7", "wi-?fi ?7\\b|\\bbe\\d{3,5}\\b"),
            rule("wifi-6e", "wi-?fi ?6e\\b|\\baxe\\d{3,5}\\b"),
            rule("wifi-6", "wi-?fi ?6\\b|\\bax\\d{3,5}\\b"),
            rule("wifi-5", "wi-?fi ?5\\b|\\bac\\d{3,4}\\b"),
            rule("wifi-4", "wi-?fi ?4\\b|\\bn\\d{3}\\b"));
    static final Map<String, String> WIFI_LABELS = labels(
            "wifi-7", "Wi-Fi 7", "wifi-6e", "Wi-Fi 6E", "wifi-6", "Wi-Fi 6", "wifi-5", "Wi-Fi 5", "wifi-4", "Wi-Fi 4");

    private static final List<Rule> PRINTS = List.of(
            rule("laser", "laser"),
            rule("phun", "in phun|inkjet|ink tank|\\btank\\b|binh muc|muc in lien tuc"),
            rule("nhiet", "in nhiet|thermal|in bill|in hoa don|in tem|in nhan"));
    static final Map<String, String> PRINT_LABELS = labels("laser", "In laser", "phun", "In phun", "nhiet", "In nhiệt");

    private static final List<Rule> FORM_FACTORS = List.of(
            rule("e-atx", "\\be-?atx\\b"),
            rule("m-atx", "\\bm-?atx\\b|micro[ -]?atx|\\bmatx\\b"),
            rule("itx", "\\b(?:mini[ -]?)?itx\\b"),
            rule("atx", "\\batx\\b|mid tower|full tower"));
    static final Map<String, String> FORM_FACTOR_LABELS =
            labels("e-atx", "E-ATX", "atx", "ATX", "m-atx", "Micro-ATX", "itx", "Mini-ITX");

    static final Map<String, String> COOLER_LABELS = labels("khi", "Tản nhiệt khí", "nuoc", "Tản nhiệt nước (AIO)");
    static final Map<String, String> NETWORK_LABELS = labels("5G", "5G", "4G", "4G", "Wi-Fi", "Wi-Fi");

    private static final Pattern REFRESH_HZ = Pattern.compile("(?<![\\d.])(\\d{2,3})\\s*hz\\b");
    private static final Pattern WATTS = Pattern.compile("(?<![\\d.])(\\d{3,4})\\s?w\\b");
    private static final Pattern CHIPSETS = Pattern.compile("\\b([abhxzq]\\d{3})([a-z]{0,2})(?:\\b|-)");
    private static final Pattern RAM_TYPES = Pattern.compile("\\b((?:lp)?ddr) ?([345]x?)\\b");
    private static final Pattern VRAM_GB = Pattern.compile("(?<![\\d.])(\\d{1,2})\\s?g(?:b|d\\d)?\\b");
    private static final Pattern WATER = Pattern.compile("tan nhiet nuoc|\\baio\\b|liquid|water");
    private static final Pattern CPU_PREFIX = Pattern.compile("^(i|core|ultra|r|rai)(\\d)-");
    private static final Pattern APPLE_CHIP = Pattern.compile("^apple-(m\\d+)(?:-(pro|max|ultra))?$");

    private ProductTraits() {}

    /** Thuộc tính của một sản phẩm. {@code categoryName} là tên danh mục đã đổi sang tiếng Việt. */
    static Map<String, String> of(String name, String categoryName, ProductConfig config, String gpu) {
        return of(name, categoryName, config, gpu, null);
    }

    /**
     * {@code screenSpec} là thông số "Kích thước màn hình" (đã thu gọn, nhiều dòng nối " | "), chỉ dùng khi tên không
     * ghi inch: "Lenovo Idea Tab 8GB 128GB" có thông số "11 inches".
     */
    static Map<String, String> of(
            String name, String categoryName, ProductConfig config, String gpu, String screenSpec) {
        String text = normalize(name);
        Map<String, String> traits = new HashMap<>();
        String kind = kind(text);
        if (kind == null && categoryName != null) kind = CATEGORY_KIND.get(categoryName);
        put(traits, TYPE, kind);
        put(traits, RAM, config.ramGb() == null ? null : config.ramGb().toString());
        put(
                traits,
                STORAGE,
                config.storageGb() == null ? null : config.storageGb().toString());
        put(traits, CPU, config.cpu());
        put(traits, CPU_LINE, cpuLine(config.cpu()));
        put(traits, GPU, gpu);
        Double screen = config.screenInch() != null ? config.screenInch() : ProductConfig.screenOfSpec(screenSpec);
        put(traits, SCREEN, screen == null ? null : ProductConfig.inches(screen));
        put(traits, NETWORK, config.network());
        put(traits, WATCH_SIZE, config.caseMm() == null ? null : config.caseMm().toString());
        put(traits, RESOLUTION, first(RESOLUTIONS, text));
        put(traits, PANEL, first(PANELS, text));
        put(traits, CONNECTION, first(CONNECTIONS, text));
        put(traits, WIFI, first(WIFIS, text));
        put(traits, PRINT_TECH, first(PRINTS, text));
        put(traits, FORM_FACTOR, first(FORM_FACTORS, text));
        put(traits, REFRESH, number(REFRESH_HZ, text, 30, 600));
        put(traits, WATT, "nguon".equals(kind) ? number(WATTS, text, 200, 3000) : null);
        put(traits, VRAM, "card-do-hoa".equals(kind) ? number(VRAM_GB, text, 1, 48) : null);
        put(traits, COOLER, "tan-nhiet".equals(kind) ? (WATER.matcher(text).find() ? "nuoc" : "khi") : null);
        if ("mainboard".equals(kind)) {
            Matcher m = CHIPSETS.matcher(text);
            if (m.find()) {
                // Hậu tố "E" là chipset khác (X870E, B650E); sau đó mới là kích cỡ bo: "B760M" Micro-ATX, "B760I"
                // Mini-ITX khi tên không ghi kích cỡ.
                String suffix = m.group(2);
                boolean extreme = suffix.startsWith("e");
                put(traits, CHIPSET, m.group(1) + (extreme ? "e" : ""));
                String size = extreme ? suffix.substring(1) : suffix;
                if (!traits.containsKey(FORM_FACTOR) && size.startsWith("m")) put(traits, FORM_FACTOR, "m-atx");
                if (!traits.containsKey(FORM_FACTOR) && size.startsWith("i")) put(traits, FORM_FACTOR, "itx");
            }
        }
        Matcher ram = RAM_TYPES.matcher(text);
        if (ram.find()) put(traits, RAM_TYPE, ram.group(1) + ram.group(2));
        return Map.copyOf(traits);
    }

    static String kind(String normalized) {
        String[] words = normalized.split(" ");
        // "Thiết bị ghi hình/ Webcam …", "Thiết bị họp trực tuyến/ Webcam …": cho phép bỏ qua cả cụm mô tả đứng trước.
        int maxSkip = normalized.startsWith("thiet bi ") ? 4 : 2;
        for (int skip = 0; skip <= maxSkip && skip < words.length; skip++) {
            String rest = String.join(" ", Arrays.copyOfRange(words, skip, words.length));
            for (Kind k : KINDS) if (k.start().matcher(rest).lookingAt()) return k.code();
        }
        return null;
    }

    /** "i5-13420h" → "core-i5", "ultra7-155h" → "ultra-7", "apple-m4-pro" → "apple-m4-pro". */
    static String cpuLine(String cpu) {
        if (cpu == null) return null;
        Matcher apple = APPLE_CHIP.matcher(cpu);
        if (apple.matches()) return "apple-" + apple.group(1) + (apple.group(2) == null ? "" : "-" + apple.group(2));
        Matcher m = CPU_PREFIX.matcher(cpu);
        if (!m.find()) return null;
        return switch (m.group(1)) {
            case "i" -> "core-i" + m.group(2);
            case "core" -> "core-" + m.group(2);
            case "ultra" -> "ultra-" + m.group(2);
            case "r" -> "ryzen-" + m.group(2);
            default -> "ryzen-ai-" + m.group(2);
        };
    }

    static String cpuLineLabel(String code) {
        if (code.startsWith("apple-"))
            return "Apple " + code.substring(6).toUpperCase(Locale.ROOT).replace("-", " ");
        if (code.startsWith("core-i")) return "Core i" + code.substring(6);
        if (code.startsWith("core-")) return "Core " + code.substring(5);
        if (code.startsWith("ultra-")) return "Core Ultra " + code.substring(6);
        if (code.startsWith("ryzen-ai-")) return "Ryzen AI " + code.substring(9);
        if (code.startsWith("ryzen-")) return "Ryzen " + code.substring(6);
        return code;
    }

    static String normalize(String name) {
        return Formats.normalize(Objects.toString(name, ""))
                .replaceAll("[/|,()\\[\\]]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static Kind kind(String code, String label, String starts) {
        return new Kind(code, label, Pattern.compile("(?:" + starts + ")\\b"));
    }

    private static Rule rule(String code, String regex) {
        return new Rule(code, Pattern.compile(regex));
    }

    private static String first(List<Rule> rules, String text) {
        for (Rule rule : rules) if (rule.pattern().matcher(text).find()) return rule.code();
        return null;
    }

    private static String number(Pattern pattern, String text, int min, int max) {
        Matcher m = pattern.matcher(text);
        while (m.find()) {
            int value = Integer.parseInt(m.group(1));
            if (value >= min && value <= max) return Integer.toString(value);
        }
        return null;
    }

    private static void put(Map<String, String> traits, String key, String value) {
        if (value != null && !value.isBlank()) traits.put(key, value);
    }

    private static Map<String, String> labels(String... pairs) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) map.put(pairs[i], pairs[i + 1]);
        return map;
    }
}
