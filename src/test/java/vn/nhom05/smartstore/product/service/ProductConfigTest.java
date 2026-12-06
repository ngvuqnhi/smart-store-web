package vn.nhom05.smartstore.product.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ProductConfigTest {
    static ProductConfig config(String name) {
        return ProductConfig.of(SpecMatch.compact(name), Map.of());
    }

    @Test
    void readsLaptopConfigurationListAndSkipsGraphicsMemory() {
        assertThat(config("Laptop Acer Aspire Lite 14 AL14-47P-R0TR (R5 3500U/ 8GB/ 512GB SSD/ 14 inch)"))
                .isEqualTo(new ProductConfig(8, 512, "r5-3500u", 14.0, null));
        assertThat(config("Laptop Acer Aspire Lite 14 AL14-47P-R0TR (Ryzen 5 3500U/ 16GB/ 512GB/ 14 inch FHD)"))
                .isEqualTo(new ProductConfig(16, 512, "r5-3500u", 14.0, null));
        assertThat(config("Laptop Asus TUF Gaming F16 FX607VJG-TU458W (Core 5 205H/ 16GB/ 512GB SSD/ RTX 3050 6Gb/ 16"
                        + " inch WUXGA/ 144Hz)"))
                .isEqualTo(new ProductConfig(16, 512, "core5-205h", 16.0, null));
        assertThat(config("Laptop HP Workstation Zbook X G2a DS3X6AT (R7 AI 450/ 48Gb/ 1TB SSD/ 14 inch)"))
                .isEqualTo(new ProductConfig(48, 1024, "r7-450", 14.0, null));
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
        assertThat(config("Thẻ nhớ MicroSD Cusu 32GB Class 10").known()).isFalse();
        assertThat(config("Card màn hình Gigabyte RTX 4060 Eagle 8GB GDDR6").ramGb())
                .isNull();
    }

    @Test
    void readsCompactRetailerNotationWithoutTakingMobileNetworksForRam() {
        assertThat(config(
                        "Laptop ACER Nitro ANV15-52-50VA (C5-210H/ 16GD5/ 512G/ 15.6″ FHD 180Hz/ W11/ RTX3050) – Đen"))
                .extracting(ProductConfig::ramGb, ProductConfig::storageGb)
                .containsExactly(16, 512);
        assertThat(config("Laptop DELL 15 Pro Essential PV 15250 VKVKD (C3-100U/ 8G/ 512G/ 15.6″ FHD 120Hz)"))
                .extracting(ProductConfig::ramGb, ProductConfig::storageGb)
                .containsExactly(8, 512);
        assertThat(config("Camera ip wifi imou IPC-B7ED (2K 5MP/ Quay quét/ 4G/ Pin năng lượng mặt trời)")
                        .ramGb())
                .isNull();
    }

    @Test
    void hyphenatedCpuNamesAreRead() {
        assertThat(config("Laptop Asus Zenbook 14 UX3405CA-ST1713W (Ultra 5-225H/ 16GB/ 512GB)")
                        .cpu())
                .isEqualTo("ultra5-225h");
        assertThat(ProductConfig.cpuOf("Intel Core 7-240H (10 lõi / 16 luồng, tần số cơ bản 1.8 GHz)"))
                .isEqualTo("core7-240h");
    }

    @Test
    void cpuLabelsAreWrittenTheWayRetailersSellThem() {
        assertThat(ProductConfig.cpuLabel("i5-14400")).isEqualTo("Core i5-14400");
        assertThat(ProductConfig.cpuLabel("ultra5-225h")).isEqualTo("Core Ultra 5 225H");
        assertThat(ProductConfig.cpuLabel("core5-210h")).isEqualTo("Core 5 210H");
        assertThat(ProductConfig.cpuLabel("rai9-465")).isEqualTo("Ryzen AI 9 465");
        assertThat(ProductConfig.cpuLabel("r5-3500u")).isEqualTo("Ryzen 5 3500U");
        assertThat(ProductConfig.cpuLabel("apple-m4-pro")).isEqualTo("Apple M4 Pro");
    }

    @Test
    void appleCpuGenerationsAndTiersRemainDistinct() {
        assertThat(config("Apple MacBook Air M4 16GB 512GB").cpu()).isEqualTo("apple-m4");
        assertThat(config("Apple MacBook Pro M4 Pro 24GB 512GB").cpu()).isEqualTo("apple-m4-pro");
        assertThat(config("Ổ cứng SSD M2 512GB").cpu()).isNull();
        assertThat(config("Pc đồng bộ iMac M4 24 inch 2024 16GB/512GB").cpu()).isEqualTo("apple-m4");
        assertThat(config("Laptop MacBook Pro 2020 13.3\" MYDC2SA/A (M1/8GB/SSD512GB)")
                        .cpu())
                .isEqualTo("apple-m1");
    }

    @Test
    void accessoriesAndModelCodesAreNotReadAsProcessors() {
        assertThat(config("AppleCare+ cho Macbook Pro 13 inch M1").cpu()).isNull();
        assertThat(config("Phủ phím Innostyle (USA) Keyguard cho Macbook Air M1")
                        .cpu())
                .isNull();
        assertThat(config("Cáp sạc Apple USB-C sang MagSafe 3 cho Macbook M3").cpu())
                .isNull();
        assertThat(config("Bếp từ 2 vùng nấu Hafele HC-I73244B (536.61.717)").cpu())
                .isNull();
        assertThat(config("Laptop Dell Vostro (i7-1255U/ 16GB/ 512GB SSD)").cpu())
                .isEqualTo("i7-1255u");
    }

    @Test
    void readsScreenSizeAndNetworkWrittenInEachRetailersStyle() {
        assertThat(config("Màn hình Dell P2422H (23.8 inch/FHD/IPS)").screenInch())
                .isEqualTo(23.8);
        assertThat(config("Màn hình gaming E-Dra EGM27F3PR (27Inch/ Full HD)").screenInch())
                .isEqualTo(27.0);
        assertThat(config("Smart Tivi Samsung 65\" QLED Q8FA").screenInch()).isEqualTo(65.0);
        assertThat(config("Laptop ACER Nitro (C5-210H/ 16GD5/ 512G/ 15.6″ FHD 180Hz)")
                        .screenInch())
                .isEqualTo(15.6);
        assertThat(config("Applecare+ cho iPad Pro 11-inch (M5)").screenInch()).isEqualTo(11.0);
        assertThat(config("Apple MacBook Pro M3 14 inch (màn hình 14.2 inch)").screenInch())
                .isEqualTo(14.2);
        assertThat(config("Hub chuyển đổi Mophie USB-C 7 in 1").screenInch()).isNull();
        assertThat(config("Bao da iPad 11 inch và 13 inch").screenInch()).isNull();

        assertThat(config("iPad Air 11 inch M3 Wifi 128GB").network()).isEqualTo("Wi-Fi");
        assertThat(config("iPad Air M2 11 inch 5G - 128GB Wifi").network()).isEqualTo("5G");
        assertThat(config("Samsung Galaxy Tab A11 LTE (4GB/64GB)").network()).isEqualTo("4G");
        assertThat(config("Chuột không dây Logitech 2.4G").network()).isNull();
    }

    @Test
    void sameScreenAcceptsRoundingOnlyAcrossRetailersStyles() {
        assertThat(ProductConfig.sameScreen(23.8, 24)).isTrue();
        assertThat(ProductConfig.sameScreen(21.45, 22)).isTrue();
        assertThat(ProductConfig.sameScreen(21.45, 21.5)).isTrue();
        assertThat(ProductConfig.sameScreen(13.6, 13)).isTrue();
        assertThat(ProductConfig.sameScreen(23.8, 24.5)).isFalse();
        assertThat(ProductConfig.sameScreen(13.3, 14)).isFalse();
        assertThat(ProductConfig.sameScreen(10.2, 10.5)).isFalse();
        assertThat(ProductConfig.sameScreen(32, 34)).isFalse();
    }

    @Test
    void screenOrNetworkConflictsOnlyWhenBothListingsStateThem() {
        assertThat(config("Màn hình MSI PRO MP251 E14L (24.5 inch/FHD)")
                        .conflictsInScreenOrNetwork(config("Màn hình MSI PRO MP275 E14L 27 inch")))
                .isTrue();
        assertThat(config("Màn hình Dell P2422H (23.8 inch/FHD/IPS)")
                        .conflictsInScreenOrNetwork(config("Màn hình Dell P2422H 24 inch")))
                .isFalse();
        var wifi = config("Samsung Galaxy Tab S11 Wifi 12GB 128GB");
        assertThat(wifi.conflictsInScreenOrNetwork(config("Samsung Galaxy Tab S11 5G 12GB 128GB")))
                .isTrue();
        assertThat(wifi.conflictsInScreenOrNetwork(config("Samsung Galaxy Tab S11 12GB 128GB")))
                .isFalse();
    }

    @Test
    void pipelineSpecsComeBeforeTheName() {
        var config = ProductConfig.of(
                SpecMatch.compact("Laptop ASUS TUF Gaming A16 FA607NUQ-RL007W"),
                Map.of("ram", "16gb ddr5 (2x8gb)", "storage", "512gb ssd m.2 nvme"));
        assertThat(config).isEqualTo(new ProductConfig(16, 512, null));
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
