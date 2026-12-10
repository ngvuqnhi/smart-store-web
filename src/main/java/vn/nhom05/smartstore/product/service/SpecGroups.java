package vn.nhom05.smartstore.product.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import vn.nhom05.smartstore.common.Formats;
import vn.nhom05.smartstore.product.dto.Spec;
import vn.nhom05.smartstore.product.dto.SpecSection;

/** Chia thông số nhà bán thành nhóm (GPU, CPU, RAM, lưu trữ…) theo từ khóa trong tên thông số đã bỏ dấu. */
final class SpecGroups {
    private record Group(String name, List<String> keywords) {}

    private static final List<Group> GROUPS = List.of(
            new Group("Đồ họa (GPU)", List.of("card", "vga", "gpu", "do hoa")),
            new Group(
                    "Bộ xử lý (CPU)", List.of("cpu", "chip", "chipset", "vi xu ly", "bo xu ly", "so nhan", "so luong")),
            new Group("RAM", List.of("ram", "bus")),
            new Group("Lưu trữ", List.of("o cung", "ssd", "hdd", "luu tru", "bo nho trong", "rom", "emmc", "the nho")),
            new Group(
                    "Màn hình",
                    List.of("man hinh", "do phan giai", "tan so quet", "tam nen", "cam ung", "do sang", "inch")),
            new Group("Pin và sạc", List.of("pin", "sac", "adapter", "nguon", "cong suat")),
            new Group(
                    "Kết nối và cổng",
                    List.of("cong", "ket noi", "wifi", "wi fi", "bluetooth", "usb", "hdmi", "lan", "jack", "khe")),
            new Group("Âm thanh và camera", List.of("am thanh", "loa", "micro", "camera", "webcam")),
            new Group(
                    "Thiết kế và trọng lượng",
                    List.of("trong luong", "khoi luong", "kich thuoc", "chat lieu", "mau", "thiet ke", "day")),
            new Group("Hệ điều hành", List.of("he dieu hanh", "windows", "phan mem")),
            new Group("Thông tin khác", List.of()));

    private SpecGroups() {}

    static List<SpecSection> sections(List<Spec> specs) {
        Map<Integer, List<Spec>> groups = new TreeMap<>();
        for (Spec spec : specs)
            groups.computeIfAbsent(of(key(spec.name())), g -> new ArrayList<>()).add(spec);
        return groups.entrySet().stream()
                .map(e -> new SpecSection(name(e.getKey()), e.getValue()))
                .toList();
    }

    /** Vị trí nhóm của thông số (theo khóa đã chuẩn hóa); không khớp nhóm nào thì vào "Thông tin khác". */
    static int of(String key) {
        String padded = " " + key + " ";
        for (int i = 0; i < GROUPS.size() - 1; i++)
            for (String keyword : GROUPS.get(i).keywords()) if (padded.contains(" " + keyword + " ")) return i;
        return GROUPS.size() - 1;
    }

    static String name(int group) {
        return GROUPS.get(group).name();
    }

    /** Khóa so sánh của tên hoặc giá trị thông số: bỏ dấu, chữ thường, chỉ giữ chữ và số. */
    static String key(String text) {
        return Formats.normalize(text).replaceAll("[^a-z0-9]+", " ").trim();
    }
}
