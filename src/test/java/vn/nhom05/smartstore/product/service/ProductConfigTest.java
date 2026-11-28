package vn.nhom05.smartstore.product.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Tên sản phẩm lấy từ catalog thật (Neon web_app, 24/11/2026). */
class ProductConfigTest {
    static ProductConfig config(String name) {
        return ProductConfig.of(SpecMatch.compact(name), Map.of());
    }

    @Test
    void readsLaptopConfigurationListAndSkipsGraphicsMemory() {
        assertThat(config("Laptop Acer Aspire Lite 14 AL14-47P-R0TR (R5 3500U/ 8GB/ 512GB SSD/ 14 inch)"))
                .isEqualTo(new ProductConfig(8, 512, "r5-3500u"));
        assertThat(config("Laptop Acer Aspire Lite 14 AL14-47P-R0TR (Ryzen 5 3500U/ 16GB/ 512GB/ 14 inch FHD)"))
                .isEqualTo(new ProductConfig(16, 512, "r5-3500u"));
        assertThat(config("Laptop Asus TUF Gaming F16 FX607VJG-TU458W (Core 5 205H/ 16GB/ 512GB SSD/ RTX 3050 6Gb/ 16"
                        + " inch WUXGA/ 144Hz)"))
                .isEqualTo(new ProductConfig(16, 512, "core5-205h"));
        assertThat(config("Laptop HP Workstation Zbook X G2a DS3X6AT (R7 AI 450/ 48Gb/ 1TB SSD/ 14 inch)"))
                .isEqualTo(new ProductConfig(48, 1024, "r7-450"));
        assertThat(config("Laptop HP EliteBook 6 G1i 13 BQ9M6PT (Ultra 7 255U/ 16GB/ 512GB SSD/ 13.3 inch WUXGA)")
                        .cpu())
                .isEqualTo(config("Laptop HP EliteBook Core Ultra 7 255U").cpu());
        assertThat(config("Laptop Dell Vostro 3520 (Core i5-1235U/ 8GB/ 256GB SSD)")
                        .cpu())
                .isEqualTo(config("Laptop Dell (i5 1235U/ 16GB)").cpu());
    }

    @Test
    void readsPhonesRamSticksAndDrives() {
        assertThat(config("Điện thoại Nubia A56 4GB 128GB")).isEqualTo(new ProductConfig(4, 128, null));
        assertThat(config("iPhone 15 Pro Max 256GB")).isEqualTo(new ProductConfig(null, 256, null));
        assertThat(config("Ram PC HIKSEMI Future 16GB DDR5 5600MHz").ramGb()).isEqualTo(16);
        assertThat(config("Ổ cứng SSD Samsung 990 Pro 2TB PCIe NVMe").storageGb())
                .isEqualTo(2048);
        // Thẻ nhớ 32GB: không đoán là RAM hay bộ nhớ trong; card màn hình 8GB GDDR6 không có RAM.
        assertThat(config("Thẻ nhớ MicroSD Cusu 32GB Class 10").known()).isFalse();
        assertThat(config("Card màn hình Gigabyte RTX 4060 Eagle 8GB GDDR6").ramGb())
                .isNull();
    }

    @Test
    void pipelineSpecsComeBeforeTheName() {
        var config = ProductConfig.of(
                SpecMatch.compact("Laptop ASUS TUF Gaming A16 FA607NUQ-RL007W"),
                Map.of("ram", "16gb ddr5 (2x8gb)", "storage", "512gb ssd m.2 nvme"));
        assertThat(config).isEqualTo(new ProductConfig(16, 512, null));
        // Hai dòng thông số ổ cứng khác nhau: không chắc chắn.
        assertThat(ProductConfig.of("laptop", Map.of("storage", "1tb hdd | 512gb ssd"))
                        .storageGb())
                .isNull();
    }

    @Test
    void groupsWithoutConflictStayWhole() {
        List<String> names = List.of(
                "Laptop ASUS TUF Gaming A16 FA607NUQ-RL007W",
                "Laptop Asus TUF Gaming A16 FA607NUQ-RL007W (R7 170/ 16GB/ 512GB SSD/ RTX 4050)");
        assertThat(ProductConfig.partition(names, ProductConfigTest::config)).containsExactly(names);
    }

    @Test
    void conflictingConfigurationsAreSplitAndUnclearListingsLeftOut() {
        String eight = "Laptop Acer Aspire Lite 14 AL14-47P-R0TR (R5 3500U/ 8GB/ 512GB SSD/ 14 inch)";
        String sixteen = "Laptop Acer Aspire Lite 14 AL14-47P-R0TR (Ryzen 5 3500U/ 16GB/ 512GB/ 14 inch FHD)";
        String sixteenToo = "Laptop Acer Aspire Lite 14 AL14-47P-R0TR 16GB RAM";
        String unclear = "Laptop Acer Aspire Lite 14 AL14-47P-R0TR";
        assertThat(ProductConfig.partition(List.of(eight, unclear, sixteen, sixteenToo), ProductConfigTest::config))
                .containsExactlyInAnyOrder(List.of(eight), List.of(sixteen, sixteenToo));
    }
}
