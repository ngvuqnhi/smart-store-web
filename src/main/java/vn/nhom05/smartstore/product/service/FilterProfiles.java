package vn.nhom05.smartstore.product.service;

import static vn.nhom05.smartstore.product.service.ProductTraits.CHIPSET;
import static vn.nhom05.smartstore.product.service.ProductTraits.CONNECTION;
import static vn.nhom05.smartstore.product.service.ProductTraits.COOLER;
import static vn.nhom05.smartstore.product.service.ProductTraits.CPU;
import static vn.nhom05.smartstore.product.service.ProductTraits.CPU_LINE;
import static vn.nhom05.smartstore.product.service.ProductTraits.FORM_FACTOR;
import static vn.nhom05.smartstore.product.service.ProductTraits.GPU;
import static vn.nhom05.smartstore.product.service.ProductTraits.NETWORK;
import static vn.nhom05.smartstore.product.service.ProductTraits.PANEL;
import static vn.nhom05.smartstore.product.service.ProductTraits.PRINT_TECH;
import static vn.nhom05.smartstore.product.service.ProductTraits.RAM;
import static vn.nhom05.smartstore.product.service.ProductTraits.RAM_TYPE;
import static vn.nhom05.smartstore.product.service.ProductTraits.REFRESH;
import static vn.nhom05.smartstore.product.service.ProductTraits.RESOLUTION;
import static vn.nhom05.smartstore.product.service.ProductTraits.SCREEN;
import static vn.nhom05.smartstore.product.service.ProductTraits.STORAGE;
import static vn.nhom05.smartstore.product.service.ProductTraits.TYPE;
import static vn.nhom05.smartstore.product.service.ProductTraits.VRAM;
import static vn.nhom05.smartstore.product.service.ProductTraits.WATCH_SIZE;
import static vn.nhom05.smartstore.product.service.ProductTraits.WATT;
import static vn.nhom05.smartstore.product.service.ProductTraits.WIFI;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import vn.nhom05.smartstore.common.Formats;
import vn.nhom05.smartstore.product.dto.CatalogFacets.PricePreset;

/**
 * Bộ lọc riêng của từng danh mục: danh sách bộ lọc theo thứ tự hiện, nhãn đổi theo danh mục ("Bộ nhớ trong" của điện
 * thoại, "Ổ cứng" của laptop) và khoảng giá chọn nhanh. Danh mục tra theo tên tiếng Việt đã gộp mã trùng nghĩa.
 */
final class FilterProfiles {
    static final String BRAND = "brand";
    static final String SUPPLIER = "supplier";

    enum Order {
        NUMBER,
        FIXED,
        COUNT
    }

    record Facet(String key, String label, String allLabel, Order order, Function<String, String> naming) {
        String optionLabel(String value) {
            return naming.apply(value);
        }
    }

    record Profile(String name, List<String> facets, Map<String, String> labels, List<PricePreset> prices) {
        String label(Facet facet) {
            return labels.getOrDefault(facet.key(), facet.label());
        }
    }

    private static final Function<String, String> UPPER = v -> v.toUpperCase(Locale.ROOT);

    static final Map<String, Facet> FACETS = Map.ofEntries(
            facet(TYPE, "Loại sản phẩm", "Tất cả loại", Order.COUNT, v -> ProductTraits.KIND_LABELS.getOrDefault(v, v)),
            facet(BRAND, "Thương hiệu", "Tất cả thương hiệu", Order.COUNT, v -> v),
            facet(RAM, "RAM", "Tất cả dung lượng", Order.NUMBER, v -> v + " GB"),
            facet(STORAGE, "Ổ cứng", "Tất cả dung lượng", Order.NUMBER, v -> Formats.capacity(Integer.valueOf(v))),
            facet(CPU_LINE, "Dòng CPU", "Tất cả dòng CPU", Order.COUNT, ProductTraits::cpuLineLabel),
            facet(CPU, "Mã CPU", "Tất cả mã CPU", Order.COUNT, UPPER),
            facet(GPU, "Card đồ họa", "Tất cả card đồ họa", Order.COUNT, UPPER),
            facet(SCREEN, "Kích thước màn hình", "Tất cả kích thước", Order.NUMBER, v -> v + " inch"),
            facet(RESOLUTION, "Độ phân giải", "Tất cả độ phân giải", Order.FIXED, ProductTraits.RESOLUTION_LABELS::get),
            facet(REFRESH, "Tần số quét", "Tất cả tần số", Order.NUMBER, v -> v + " Hz"),
            facet(PANEL, "Tấm nền", "Tất cả tấm nền", Order.FIXED, ProductTraits.PANEL_LABELS::get),
            facet(NETWORK, "Kết nối mạng", "Tất cả kết nối", Order.FIXED, ProductTraits.NETWORK_LABELS::get),
            facet(CONNECTION, "Kết nối", "Có dây và không dây", Order.FIXED, ProductTraits.CONNECTION_LABELS::get),
            facet(RAM_TYPE, "Loại RAM", "Tất cả loại RAM", Order.COUNT, UPPER),
            facet(CHIPSET, "Chipset", "Tất cả chipset", Order.COUNT, UPPER),
            facet(WATT, "Công suất", "Tất cả công suất", Order.NUMBER, v -> v + " W"),
            facet(COOLER, "Kiểu tản nhiệt", "Tất cả kiểu", Order.FIXED, ProductTraits.COOLER_LABELS::get),
            facet(FORM_FACTOR, "Kích cỡ", "Tất cả kích cỡ", Order.FIXED, ProductTraits.FORM_FACTOR_LABELS::get),
            facet(WIFI, "Chuẩn Wi-Fi", "Tất cả chuẩn", Order.FIXED, ProductTraits.WIFI_LABELS::get),
            facet(PRINT_TECH, "Công nghệ in", "Tất cả công nghệ", Order.FIXED, ProductTraits.PRINT_LABELS::get),
            facet(VRAM, "Bộ nhớ card (VRAM)", "Tất cả dung lượng", Order.NUMBER, v -> v + " GB"),
            facet(WATCH_SIZE, "Cỡ mặt đồng hồ", "Tất cả cỡ mặt", Order.NUMBER, v -> v + " mm"),
            facet(SUPPLIER, "Nhà bán", "Tất cả nhà bán", Order.COUNT, v -> v));

    /** Thứ tự cố định của các bộ lọc dạng danh sách chọn (Full HD trước 2K, IPS trước VA…). */
    static final Map<String, List<String>> FIXED_ORDER = Map.of(
            RESOLUTION, List.copyOf(ProductTraits.RESOLUTION_LABELS.keySet()),
            PANEL, List.copyOf(ProductTraits.PANEL_LABELS.keySet()),
            NETWORK, List.copyOf(ProductTraits.NETWORK_LABELS.keySet()),
            CONNECTION, List.copyOf(ProductTraits.CONNECTION_LABELS.keySet()),
            COOLER, List.copyOf(ProductTraits.COOLER_LABELS.keySet()),
            FORM_FACTOR, List.copyOf(ProductTraits.FORM_FACTOR_LABELS.keySet()),
            WIFI, List.copyOf(ProductTraits.WIFI_LABELS.keySet()),
            PRINT_TECH, List.copyOf(ProductTraits.PRINT_LABELS.keySet()));

    private static final long M = 1_000_000L;
    private static final List<PricePreset> GENERAL = prices(1 * M, 5 * M, 15 * M);
    private static final List<PricePreset> COMPUTER = prices(15 * M, 20 * M, 30 * M);
    private static final List<PricePreset> PHONE = prices(5 * M, 10 * M, 20 * M);
    private static final List<PricePreset> SCREEN_PRICES = prices(3 * M, 5 * M, 10 * M);
    private static final List<PricePreset> TV = prices(10 * M, 20 * M, 40 * M);
    private static final List<PricePreset> PART = prices(1 * M, 2 * M, 4 * M);
    private static final List<PricePreset> SMALL = prices(500_000, 1 * M, 3 * M);
    private static final List<PricePreset> APPLIANCE = prices(2 * M, 5 * M, 10 * M);

    static final Profile DEFAULT = new Profile("", List.of(TYPE, BRAND, SUPPLIER), Map.of(), GENERAL);

    private static final Map<String, Profile> BY_CATEGORY = new HashMap<>();

    static {
        add(COMPUTER, Map.of(STORAGE, "Ổ cứng"), "Laptop", BRAND, RAM, STORAGE, CPU_LINE, GPU, SCREEN, REFRESH);
        add(COMPUTER, Map.of(STORAGE, "Ổ cứng"), "Máy tính để bàn", TYPE, BRAND, RAM, STORAGE, CPU_LINE, GPU);
        add(COMPUTER, Map.of(STORAGE, "Ổ cứng"), "Máy tính gaming", BRAND, RAM, STORAGE, CPU_LINE, GPU);
        add(PHONE, Map.of(STORAGE, "Bộ nhớ trong"), "Điện thoại", BRAND, RAM, STORAGE, NETWORK);
        add(PHONE, Map.of(STORAGE, "Bộ nhớ trong"), "Máy tính bảng", BRAND, RAM, STORAGE, SCREEN, NETWORK);
        add(PHONE, Map.of(STORAGE, "Bộ nhớ trong"), "Điện thoại & máy tính bảng", TYPE, BRAND, RAM, STORAGE, NETWORK);
        add(PHONE, Map.of(STORAGE, "Dung lượng", CPU_LINE, "Chip"), "Sản phẩm Apple", TYPE, RAM, STORAGE, CPU_LINE);
        add(SCREEN_PRICES, Map.of(), "Màn hình", TYPE, BRAND, SCREEN, RESOLUTION, REFRESH, PANEL);
        add(TV, Map.of(PANEL, "Công nghệ màn hình"), "Tivi", TYPE, BRAND, SCREEN, RESOLUTION, PANEL);
        add(TV, Map.of(), "Máy chiếu", TYPE, BRAND, RESOLUTION);
        add(PHONE, Map.of(GPU, "Chip đồ họa"), "Card đồ họa", BRAND, GPU, VRAM);
        add(prices(3 * M, 6 * M, 10 * M), Map.of(), "CPU", BRAND, CPU_LINE, CPU);
        add(PART, Map.of(RAM, "Dung lượng"), "RAM", BRAND, RAM, RAM_TYPE);
        add(SCREEN_PRICES, Map.of(), "Bo mạch chủ", BRAND, CHIPSET, FORM_FACTOR);
        add(PART, Map.of(), "Nguồn máy tính", BRAND, WATT);
        add(PART, Map.of(FORM_FACTOR, "Kích cỡ bo mạch hỗ trợ"), "Vỏ máy tính", BRAND, FORM_FACTOR);
        add(PART, Map.of(), "Tản nhiệt CPU", BRAND, COOLER);
        add(GENERAL, Map.of(), "Linh kiện máy tính", TYPE, BRAND);
        add(GENERAL, Map.of(STORAGE, "Dung lượng"), "Thiết bị lưu trữ", TYPE, BRAND, STORAGE);
        add(SMALL, Map.of(), "Thiết bị âm thanh", TYPE, BRAND, CONNECTION);
        add(SMALL, Map.of(), "Thiết bị chơi game", TYPE, BRAND, CONNECTION);
        add(SMALL, Map.of(), "Phụ kiện", TYPE, BRAND, CONNECTION);
        add(SMALL, Map.of(), "Thiết bị mạng", TYPE, BRAND, WIFI);
        add(APPLIANCE, Map.of(), "Máy in", TYPE, BRAND, PRINT_TECH);
        add(APPLIANCE, Map.of(), "Thiết bị văn phòng", TYPE, BRAND, PRINT_TECH);
        add(APPLIANCE, Map.of(), "Gia dụng", TYPE, BRAND);
        add(APPLIANCE, Map.of(), "Camera", TYPE, BRAND);
        add(GENERAL, Map.of(), "Đồ chơi công nghệ", TYPE, BRAND, WATCH_SIZE);
        add(GENERAL, Map.of(), "Hàng thanh lý", TYPE, BRAND);
        add(SMALL, Map.of(), "Phần mềm", TYPE, BRAND);
        add(SMALL, Map.of(), "Nhà thông minh", TYPE, BRAND);
        add(SMALL, Map.of(), "Micro", TYPE, BRAND, CONNECTION);
    }

    /** Kết quả tìm không chọn danh mục mà phần lớn cùng một loại sản phẩm thì dùng bộ lọc của loại đó. */
    private static final Map<String, String> KIND_PROFILE = Map.ofEntries(
            Map.entry("laptop", "Laptop"),
            Map.entry("pc", "Máy tính để bàn"),
            Map.entry("dien-thoai", "Điện thoại"),
            Map.entry("may-tinh-bang", "Máy tính bảng"),
            Map.entry("man-hinh", "Màn hình"),
            Map.entry("tivi", "Tivi"),
            Map.entry("may-chieu", "Máy chiếu"),
            Map.entry("card-do-hoa", "Card đồ họa"),
            Map.entry("cpu", "CPU"),
            Map.entry("ram", "RAM"),
            Map.entry("mainboard", "Bo mạch chủ"),
            Map.entry("nguon", "Nguồn máy tính"),
            Map.entry("vo-case", "Vỏ máy tính"),
            Map.entry("tan-nhiet", "Tản nhiệt CPU"),
            Map.entry("may-in", "Máy in"),
            Map.entry("tai-nghe", "Thiết bị âm thanh"),
            Map.entry("loa", "Thiết bị âm thanh"),
            Map.entry("ssd", "Thiết bị lưu trữ"),
            Map.entry("hdd", "Thiết bị lưu trữ"),
            Map.entry("usb", "Thiết bị lưu trữ"),
            Map.entry("the-nho", "Thiết bị lưu trữ"),
            Map.entry("router-wifi", "Thiết bị mạng"),
            Map.entry("switch", "Thiết bị mạng"),
            Map.entry("dong-ho", "Đồ chơi công nghệ"),
            Map.entry("ban-phim", "Thiết bị chơi game"),
            Map.entry("chuot", "Thiết bị chơi game"));

    private FilterProfiles() {}

    static Profile forKind(String kind) {
        String name = kind == null ? null : KIND_PROFILE.get(kind);
        return name == null ? DEFAULT : forCategory(name);
    }

    /** Nhóm bộ lọc của danh mục theo tên hiển thị; danh mục chưa khai báo dùng bộ lọc chung. */
    static Profile forCategory(String categoryName) {
        return categoryName == null ? DEFAULT : BY_CATEGORY.getOrDefault(categoryName, DEFAULT);
    }

    private static void add(List<PricePreset> prices, Map<String, String> labels, String name, String... facets) {
        List<String> keys = new ArrayList<>(List.of(facets));
        keys.add(SUPPLIER);
        BY_CATEGORY.put(name, new Profile(name, List.copyOf(keys), labels, prices));
    }

    private static Map.Entry<String, Facet> facet(
            String key, String label, String allLabel, Order order, Function<String, String> optionLabel) {
        return Map.entry(key, new Facet(key, label, allLabel, order, v -> {
            String text = optionLabel.apply(v);
            return text == null ? v : text;
        }));
    }

    private static List<PricePreset> prices(long low, long middle, long high) {
        return List.of(
                new PricePreset("Dưới " + money(low), null, low),
                new PricePreset(range(low, middle), low, middle),
                new PricePreset(range(middle, high), middle, high),
                new PricePreset("Trên " + money(high), high, null));
    }

    private static String range(long from, long to) {
        return from >= M ? money(from).replace(" triệu", "") + "–" + money(to) : money(from) + " – " + money(to);
    }

    private static String money(long value) {
        if (value >= M)
            return (value % M == 0 ? Long.toString(value / M) : String.valueOf(value / (double) M)) + " triệu";
        return (value / 1000) + " nghìn";
    }
}
