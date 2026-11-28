package vn.nhom05.smartstore.product.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

/** Tên sản phẩm lấy từ catalog thật (21/11/2026). */
class SpecMatchTest {
    static boolean ram(String value, String name, String specs) {
        return SpecMatch.of("ram", value)
                .matches(SpecMatch.compact(name), specs == null ? Map.of() : Map.of("ram", SpecMatch.compact(specs)));
    }

    @Test
    void ramMatchesLaptopConfigurationsRamSticksAndSpecs() {
        assertThat(ram(
                        "16GB",
                        "Laptop SingPC M16 GLXi595-W (i5 1235U/ 16GB/ 512GB SSD/ 14 inch FHD+/ Win 11 Pro/ 2Y)",
                        null))
                .isTrue();
        assertThat(ram("16 gb", "Ram PC HIKSEMI Future 16GB DDR5 5600MHz", null))
                .isTrue();
        assertThat(ram("16GB", "Laptop Dell Latitude 7420", "16Gb DDR5 5600")).isTrue();
    }

    @Test
    void ramDoesNotMatchStorageOrLargerNumbers() {
        // Thẻ nhớ/USB 32GB không phải RAM 32GB; 16GB không khớp 116GB; dung lượng ổ cứng không phải RAM.
        assertThat(ram("32GB", "Thẻ nhớ MicroSD Cusu 32GB Class 10", null)).isFalse();
        assertThat(ram("16GB", "USB Kingston 116GB", null)).isFalse();
        assertThat(ram("512GB", "Laptop Asus (R5 150/ 16GB/ 512GB SSD/ 14 inch)", null))
                .isFalse();
        assertThat(ram("8GB", "Điện thoại Nubia A56 4GB 128GB", "4GB")).isFalse();
    }

    @Test
    void storageMatchesNameOrSpecAndRejectsBadValues() {
        var storage = SpecMatch.of("storage", "512GB");
        assertThat(storage.matches(SpecMatch.compact("Ổ SSD Kingspec P3-512 512GB (SATA3/ 2.5Inch)"), Map.of()))
                .isTrue();
        assertThat(storage.matches(SpecMatch.compact("Laptop Dell"), Map.of("storage", "512gb ssd nvme")))
                .isTrue();
        assertThat(storage.matches(SpecMatch.compact("Ổ cứng 2512GB"), Map.of()))
                .isFalse();
        for (String bad : new String[] {"%", "16", "DDR4", "16GB DDR4", "", "99999GB"})
            assertThat(SpecMatch.of("ram", bad)).as(bad).isNull();
        assertThat(SpecMatch.filterOf("laptop_ram")).isEqualTo("ram");
        assertThat(SpecMatch.filterOf("Dung lượng ổ cứng")).isEqualTo("storage");
        assertThat(SpecMatch.filterOf("Màu sắc")).isNull();
    }

    @Test
    void storageFilterReadsTheStoragePositionAndCellphonesCodes() {
        // RAM 16GB trong dãy cấu hình không phải ổ cứng 16GB.
        var storage16 = SpecMatch.of("storage", "16GB");
        assertThat(storage16.matches(SpecMatch.compact("Laptop Asus (R5 150/ 16GB/ 512GB SSD/ 14 inch)"), Map.of()))
                .isFalse();
        assertThat(SpecMatch.of("storage", "512GB")
                        .matches(SpecMatch.compact("Laptop Asus (R5 150/ 16GB/ 512GB SSD/ 14 inch)"), Map.of()))
                .isTrue();
        // Mã ổ cứng của CellphoneS được đọc như trang chi tiết (Ổ cứng, Dung lượng ổ cứng); 1TB = 1024GB.
        assertThat(SpecMatch.filterOf("o_cung_laptop")).isEqualTo("storage");
        assertThat(SpecMatch.filterOf("hdd_sdd")).isEqualTo("storage");
        assertThat(SpecMatch.filterOf("memory_internal")).isEqualTo("ram");
        assertThat(SpecMatch.of("storage", "1TB").matches(SpecMatch.compact("Laptop"), Map.of("storage", "1tb ssd")))
                .isTrue();
    }
}
