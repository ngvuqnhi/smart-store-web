package vn.nhom05.smartstore.product.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Tên tiếng Việt và thứ tự hiển thị của các mã thông số trong catalog. */
final class SpecLabels {
    private static final Map<String, String> LABELS = new LinkedHashMap<>();

    static {
        String[][] rows = {
            {"manufacturer", "Hãng sản xuất"},
            {"product_condition", "Tình trạng"},
            {"cpu", "CPU"},
            {"laptop_cpu", "Dòng CPU"},
            {"chipset", "Chipset"},
            {"npu", "NPU"},
            {"vga", "Card đồ họa"},
            {"gpu", "GPU"},
            {"laptop_ram", "Dung lượng RAM"},
            {"memory_internal", "RAM"},
            {"laptop_loai_ram", "Loại RAM"},
            {"laptop_so_khe_ram", "Khe cắm RAM"},
            {"o_cung_laptop", "Ổ cứng"},
            {"hdd_sdd", "Dung lượng ổ cứng"},
            {"storage", "Bộ nhớ trong"},
            {"display_size", "Kích thước màn hình"},
            {"tv_size_man_hinh", "Kích thước màn hình"},
            {"display_resolution", "Độ phân giải màn hình"},
            {"tv_do_phan_giai_man_hinh", "Độ phân giải màn hình"},
            {"display_type", "Công nghệ màn hình"},
            {"mobile_type_of_display", "Loại màn hình"},
            {"tv_loai_man_hinh", "Loại màn hình"},
            {"laptop_tam_nen_man_hinh", "Tấm nền"},
            {"laptop_tan_so_quet", "Tần số quét"},
            {"tv_tan_so_quet", "Tần số quét"},
            {"mobile_display_features", "Tính năng màn hình"},
            {"tv_cn_hinh_anh", "Công nghệ hình ảnh"},
            {"camera_primary", "Camera sau"},
            {"camera_secondary", "Camera trước"},
            {"camera_video", "Quay video"},
            {"mobile_tinh_nang_camera", "Tính năng camera"},
            {"laptop_camera_webcam", "Webcam"},
            {"battery", "Pin"},
            {"mobile_cong_nghe_sac", "Công nghệ sạc"},
            {"mobile_cong_sac", "Cổng sạc"},
            {"os_version", "Hệ điều hành"},
            {"operating_system", "Hệ điều hành"},
            {"tv_he_dieu_hanh_tivi", "Hệ điều hành"},
            {"ports_slots", "Cổng kết nối"},
            {"tv_cong_nhan", "Cổng kết nối"},
            {"tv_cong_usb", "Cổng USB"},
            {"wlan", "Wi-Fi"},
            {"bluetooth", "Bluetooth"},
            {"tv_khong_day", "Kết nối không dây"},
            {"tv_internet", "Kết nối Internet"},
            {"gps", "GPS"},
            {"mobile_nfc", "NFC"},
            {"sim", "SIM"},
            {"loai_mang", "Mạng di động"},
            {"mobile_cam_bien", "Cảm biến"},
            {"mobile_cam_bien_van_tay", "Cảm biến vân tay"},
            {"mobile_jack_tai_nghe", "Jack tai nghe"},
            {"laptop_loai_den_ban_phim", "Đèn bàn phím"},
            {"laptop_cong_nghe_am_thanh", "Công nghệ âm thanh"},
            {"tv_cong_nghe_am_thanh", "Công nghệ âm thanh"},
            {"tv_loa", "Loa"},
            {"tv_chip", "Bộ xử lý"},
            {"laptop_bao_mat", "Bảo mật"},
            {"laptop_khe_doc_the_nho", "Khe đọc thẻ nhớ"},
            {"laptop_special_feature", "Tính năng đặc biệt"},
            {"tinh_nang_dac_biet", "Tính năng đặc biệt"},
            {"tv_tien_ich", "Tiện ích"},
            {"laptop_chat_lieu", "Chất liệu"},
            {"chat_lieu", "Chất liệu"},
            {"laptop_top_case", "Chất liệu mặt trên"},
            {"laptop_bottom_case", "Chất liệu mặt dưới"},
            {"laptop_vo_man_hinh", "Chất liệu viền màn hình"},
            {"color", "Màu sắc"},
            {"dimensions", "Kích thước"},
            {"tv_kich_thuoc", "Kích thước"},
            {"product_weight", "Trọng lượng"},
            {"tv_khoi_luong", "Trọng lượng"},
            {"included_accessories", "Phụ kiện kèm theo"},
            {"product_state", "Tình trạng máy"},
            {"warranty_information", "Bảo hành"},
        };
        for (String[] row : rows) LABELS.put(row[0], row[1]);
    }

    static final List<String> DESCRIPTION_FALLBACK = List.of("key_selling_points", "short_description");

    private SpecLabels() {}

    static String label(String code) {
        return LABELS.get(code);
    }

    static List<String> codesFor(String label) {
        return LABELS.entrySet().stream()
                .filter(e -> e.getValue().equals(label))
                .map(Map.Entry::getKey)
                .toList();
    }

    static int order(String code) {
        int i = 0;
        for (String key : LABELS.keySet()) {
            if (key.equals(code)) return i;
            i++;
        }
        return Integer.MAX_VALUE;
    }
}
