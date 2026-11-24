package vn.nhom05.smartstore.common;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Tên hiển thị tiếng Việt và icon cho mã danh mục/nhà bán của pipeline (category_code, retailer_name).
 * Mã chưa có trong bảng vẫn hiển thị được: lấy tên gốc của pipeline và icon chung.
 */
public final class CatalogLabels {
    private CatalogLabels() {}

    private record Label(String name, String icon) {}

    private static final Map<String, Label> CATEGORIES = Map.ofEntries(
            Map.entry("computers", new Label("Máy tính", "laptop")),
            Map.entry("laptops", new Label("Laptop", "laptop")),
            Map.entry("desktop_pcs", new Label("Máy tính để bàn", "pc")),
            Map.entry("all_in_one_pcs", new Label("Máy tính All-in-One", "pc")),
            Map.entry("mini_pcs", new Label("Mini PC", "pc")),
            Map.entry("workstations", new Label("Máy trạm", "pc")),
            Map.entry("computer_components", new Label("Linh kiện máy tính", "cpu")),
            Map.entry("cpus", new Label("CPU", "cpu")),
            Map.entry("graphics_cards", new Label("Card đồ họa", "gpu")),
            Map.entry("ram_modules", new Label("RAM", "ram")),
            Map.entry("solid_state_drives", new Label("Ổ cứng SSD", "ssd")),
            Map.entry("hard_disk_drives", new Label("Ổ cứng HDD", "ssd")),
            Map.entry("motherboards", new Label("Bo mạch chủ", "cpu")),
            Map.entry("power_supplies", new Label("Nguồn máy tính", "pc")),
            Map.entry("computer_cases", new Label("Vỏ máy tính", "pc")),
            Map.entry("cpu_coolers", new Label("Tản nhiệt CPU", "cpu")),
            Map.entry("displays", new Label("Màn hình & trình chiếu", "monitor")),
            Map.entry("monitors", new Label("Màn hình", "monitor")),
            Map.entry("monitor_accessories", new Label("Phụ kiện màn hình", "monitor")),
            Map.entry("projectors", new Label("Máy chiếu", "monitor")),
            Map.entry("office_equipment", new Label("Thiết bị văn phòng", "printer")),
            Map.entry("printers", new Label("Máy in", "printer")),
            Map.entry("scanners", new Label("Máy scan", "printer")),
            Map.entry("office_peripherals", new Label("Thiết bị văn phòng khác", "printer")),
            Map.entry("peripherals_accessories", new Label("Phụ kiện & thiết bị ngoại vi", "store")),
            Map.entry("keyboards", new Label("Bàn phím", "store")),
            Map.entry("mice", new Label("Chuột", "store")),
            Map.entry("webcams", new Label("Webcam", "store")),
            Map.entry("docks", new Label("Dock & hub", "store")),
            Map.entry("cables", new Label("Cáp & đầu chuyển", "store")),
            Map.entry("computer_accessories", new Label("Phụ kiện máy tính", "store")),
            Map.entry("network_storage", new Label("Mạng & lưu trữ", "network")),
            Map.entry("routers", new Label("Router", "network")),
            Map.entry("network_switches", new Label("Switch mạng", "network")),
            Map.entry("access_points", new Label("Bộ phát Wi-Fi", "network")),
            Map.entry("nas_devices", new Label("Thiết bị NAS", "database")),
            Map.entry("external_storage", new Label("Ổ cứng di động", "ssd")),
            Map.entry("mobile_tablets", new Label("Điện thoại & máy tính bảng", "store")),
            Map.entry("smartphones", new Label("Điện thoại", "store")),
            Map.entry("tablets", new Label("Máy tính bảng", "store")),
            Map.entry("mobile_accessories", new Label("Phụ kiện điện thoại", "store")),
            Map.entry("audio_video", new Label("Âm thanh & hình ảnh", "store")),
            Map.entry("headphones", new Label("Tai nghe", "store")),
            Map.entry("speakers", new Label("Loa", "store")),
            Map.entry("microphones", new Label("Micro", "store")),
            Map.entry("cameras", new Label("Camera", "store")),
            Map.entry("televisions", new Label("Tivi", "monitor")),
            Map.entry("other_electronics", new Label("Điện tử khác", "store")),
            Map.entry("smart_home", new Label("Nhà thông minh", "store")),
            Map.entry("gaming_devices", new Label("Thiết bị chơi game", "store")),
            Map.entry("home_appliances", new Label("Gia dụng", "store")),
            Map.entry("software", new Label("Phần mềm", "store")),
            // Danh mục gốc của nhà bán (category_status UNKNOWN, không có danh mục cha) mà pipeline gắn thẳng sản phẩm.
            // Cùng
            // nghĩa thì đặt cùng tên với danh mục cấu hình để web gộp thành một mục (CatalogIndex).
            Map.entry("accessories", new Label("Phụ kiện", "store")),
            Map.entry("apple", new Label("Sản phẩm Apple", "store")),
            Map.entry("audio_devices", new Label("Thiết bị âm thanh", "store")),
            Map.entry("camera", new Label("Camera", "store")),
            Map.entry("clearance_items", new Label("Hàng thanh lý", "store")),
            Map.entry("components", new Label("Linh kiện máy tính", "cpu")),
            Map.entry("computer_monitors", new Label("Màn hình", "monitor")),
            Map.entry("desktop_computers", new Label("Máy tính để bàn", "pc")),
            Map.entry("gaming_computers", new Label("Máy tính gaming", "pc")),
            Map.entry("laptop", new Label("Laptop", "laptop")),
            Map.entry("mobile_devices", new Label("Điện thoại", "store")),
            Map.entry("mobile_devices_and_tablets", new Label("Điện thoại & máy tính bảng", "store")),
            Map.entry("monitor", new Label("Màn hình", "monitor")),
            Map.entry("networking_devices", new Label("Thiết bị mạng", "network")),
            Map.entry("pc", new Label("Máy tính để bàn", "pc")),
            Map.entry("pc_components", new Label("Linh kiện máy tính", "cpu")),
            Map.entry("ram", new Label("RAM", "ram")),
            Map.entry("recording_microphone", new Label("Micro", "store")),
            Map.entry("storage_devices", new Label("Thiết bị lưu trữ", "ssd")),
            Map.entry("tablet", new Label("Máy tính bảng", "store")),
            Map.entry("tech_toys", new Label("Đồ chơi công nghệ", "store")));

    private static final Map<String, String> RETAILERS = Map.of(
            "cellphones", "CellphoneS",
            "hoanghamobile", "Hoàng Hà Mobile",
            "phucanh", "Phúc Anh",
            "phongvu", "Phong Vũ",
            "fptshop", "FPT Shop",
            "thuancomputer", "Thuận Computer");

    /** Mục dành cho sản phẩm pipeline chưa gán danh mục. */
    public static final String UNCATEGORIZED_ID = "none";

    public static final String UNCATEGORIZED_NAME = "Chưa phân loại";

    public static String categoryName(String code, String fallback) {
        Label label = code == null ? null : CATEGORIES.get(code);
        return label != null ? label.name() : fallback;
    }

    public static String categoryIcon(String code) {
        Label label = code == null ? null : CATEGORIES.get(code);
        return label != null ? label.icon() : "store";
    }

    /** retailer_name của pipeline là mã viết liền (fptshop); mã lạ thì viết hoa chữ đầu mỗi từ. */
    public static String retailerName(String code) {
        if (code == null) return "Nhà bán";
        String known = RETAILERS.get(code.toLowerCase(Locale.ROOT));
        if (known != null) return known;
        return Arrays.stream(code.split("[_\\-\\s]+"))
                .filter(word -> !word.isEmpty())
                .map(word -> Character.toUpperCase(word.charAt(0)) + word.substring(1))
                .collect(Collectors.joining(" "));
    }
}
