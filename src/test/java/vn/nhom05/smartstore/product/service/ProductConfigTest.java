package vn.nhom05.smartstore.product.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.text.Normalizer;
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
    void readsSlashListsWhoseEndsTouchOtherWords() {
        assertThat(config("Điện thoại Samsung Galaxy A07 4GB/128GB"))
                .extracting(ProductConfig::ramGb, ProductConfig::storageGb)
                .containsExactly(4, 128);
        assertThat(config("Máy tính bảng Lenovo Tab Wifi 10.1 inch 4GB/ 64GB (Xám) - ZAEH0147VN"))
                .extracting(ProductConfig::ramGb, ProductConfig::storageGb)
                .containsExactly(4, 64);
        assertThat(config("Surface Pro 7 Core i5 / 16GB / 256GB Chính Hãng"))
                .extracting(ProductConfig::ramGb, ProductConfig::storageGb)
                .containsExactly(16, 256);
        assertThat(config("MacBook Pro 16 PROLED XDR M5 Max 18CPU/40GPU/128GB/16TB/Nano 140W"))
                .extracting(ProductConfig::ramGb, ProductConfig::storageGb)
                .containsExactly(128, 16384);
        assertThat(config("USB 3.2 Kingston DataTraveler Exodia S DTXS/128GB"))
                .extracting(ProductConfig::ramGb, ProductConfig::storageGb)
                .containsExactly(null, 128);
        assertThat(config("Điện thoại iPhone 16 128GB/ Xanh"))
                .extracting(ProductConfig::ramGb, ProductConfig::storageGb)
                .containsExactly(null, 128);
        assertThat(config("Máy tính bảng Apple IPad Mini 8 5G (128Gb/ Midnight)"))
                .extracting(ProductConfig::ramGb, ProductConfig::storageGb)
                .containsExactly(null, 128);
        assertThat(config("Máy tính PAWS AI 07 (Ryzen 9/X870/64GB/RTX 5090)").ramGb())
                .isEqualTo(64);
    }

    @Test
    void readsRamBesideAMarkedDriveWithoutSlashes() {
        assertThat(config("Laptop Dell Inspiron 15 16GB 512GB SSD"))
                .extracting(ProductConfig::ramGb, ProductConfig::storageGb)
                .containsExactly(16, 512);
        assertThat(config("Laptop Lenovo IdeaPad i5-1235U 8GB 1TB SSD"))
                .extracting(ProductConfig::ramGb, ProductConfig::storageGb)
                .containsExactly(8, 1024);
        assertThat(config("Ổ cứng SSD Samsung 990 Pro 2TB PCIe NVMe").ramGb()).isNull();
    }

    @Test
    void readsColorOnlyWhereRetailersWriteIt() {
        assertThat(config("Điện thoại Apple iPhone 17 256GB - Tím Oải Hương (3P197ZP/A) - Demo")
                        .color())
                .isEqualTo("tim oai huong");
        assertThat(config("Chuột không dây Logitech Pebble M350S (Bluetooth/Wireless/ Hồng)")
                        .color())
                .isEqualTo("hong");
        assertThat(config("Loa vi tính Edifier R1380T 2.0 Màu nâu").color()).isEqualTo("nau");
        assertThat(config("USB SanDisk CZ550 256Gb USB3.2 (Màu xanh bạc hà)").color())
                .isEqualTo("xanh bac ha");
        assertThat(config("RAM Apacer 16GB (1x16G) DDR4 bus 3200 OC NOX (White)")
                        .color())
                .isEqualTo("white");
        // Tên dòng sản phẩm, loại switch, "kèm", hai màu khác nhau: không phải một màu.
        assertThat(config("Bàn phím cơ Akko 3068B (Red switch)").color()).isNull();
        assertThat(config("Ổ cứng HDD WD Purple 4TB").color()).isNull();
        assertThat(config("Loa Bluetooth Edifier MP230 (Kèm adapter)").color()).isNull();
        assertThat(config("Bàn Phím cơ Gaming EDRA EK375v2 (Đen /Xanh/ Alpha)").color())
                .isNull();
    }

    @Test
    void colorLabelKeepsTheRetailersSpelling() {
        assertThat(ProductConfig.colorLabel("iPhone 17 256GB - Tím Oải Hương (3P197ZP/A)", "tim oai huong"))
                .isEqualTo("Tím Oải Hương");
        assertThat(ProductConfig.colorLabel("Loa vi tính Edifier R1380T 2.0 Màu nâu", "nau"))
                .isEqualTo("Nâu");
        // Tên lưu dạng tách dấu (NFD) và tên viết hoa toàn bộ.
        String decomposed = Normalizer.normalize("Quạt Nzxt F120Q (Trắng)", Normalizer.Form.NFD);
        assertThat(ProductConfig.colorLabel(decomposed, "trang")).isEqualTo("Trắng");
        assertThat(ProductConfig.colorLabel("Màn Hình ACER SA272U/LED/ĐEN - Demo", "den"))
                .isEqualTo("Đen");
    }

    @Test
    void readsWatchCaseSizeButNotBandRangesOrOtherMillimetres() {
        assertThat(config("Apple Watch Series 11 GPS 42mm Vỏ Nhôm Dây cao su").caseMm())
                .isEqualTo(42);
        assertThat(config("Apple Watch Ultra 3 49mm (5G) Viền Titan Dây Alpine Size L")
                        .caseMm())
                .isEqualTo(49);
        assertThat(config("Dây đeo Apple Watch UAG DOT V2 44/45/46/49MM").caseMm())
                .isNull();
        assertThat(config("Dây đeo Apple Watch UAG Pathfinder 40/41/42mm").caseMm())
                .isNull();
        assertThat(config("Quạt tản nhiệt ARCTIC P12 120mm").caseMm()).isNull();
        assertThat(config("Ống kính Sony FE 50mm F1.8").caseMm()).isNull();
    }

    @Test
    void bandwidthIsNotCapacity() {
        assertThat(config("Ổ cứng NAS Synology 4TB HAT5300 (3.5Inch/ 7200rpm/ SATA 6Gb/s/ 5Y)"))
                .extracting(ProductConfig::ramGb, ProductConfig::storageGb)
                .containsExactly(null, 4096);
        assertThat(config("Cáp Thunderbolt 5 Belkin 80Gbps 1m").storageGb()).isNull();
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

    @Test
    void ramKitsAreTheirTotalCapacityAndHaveNoStorage() {
        ProductConfig kit = config("RAM PC Corsair DOMINATOR TITANIUM RGB 64GB (2 x 32GB) DDR5 6600 MHz");
        assertThat(kit.ramGb()).isEqualTo(64);
        assertThat(kit.storageGb()).isNull();
        assertThat(config("RAM desktop TEAM TED48G3200C2201 (1 x 8GB) DDR4 3200MHz")
                        .ramGb())
                .isEqualTo(8);
        assertThat(config("RAM Kingston Fury Beast DDR5 5600MHz").ramGb()).isNull();
        assertThat(ProductConfig.of("ram corsair", Map.of("ram", "corsair 2 x 64gb ddr5"))
                        .ramGb())
                .isEqualTo(128);
        assertThat(ProductConfig.of("laptop", Map.of("ram", "64gb (2x32gb)")).ramGb())
                .isEqualTo(64);
        assertThat(ProductConfig.of("laptop", Map.of("ram", "32gb (2x16gb) ddr5 5600"))
                        .ramGb())
                .isEqualTo(32);
    }

    @Test
    void upgradeLimitsInSpecsAreNotTheInstalledCapacity() {
        // Mini PC chưa lắp RAM: "hỗ trợ tối đa 64GB" không phải RAM 64 GB.
        assertThat(ProductConfig.of(
                                "may tinh mini",
                                Map.of(
                                        "ram",
                                        SpecMatch.compact(
                                                "Hai khe DDR5 SO-DIMM, hỗ trợ tối đa 64GB; cấu hình tiêu chuẩn chưa lắp RAM")))
                        .ramGb())
                .isNull();
        assertThat(ProductConfig.of("laptop", Map.of("storage", SpecMatch.compact("512GB PCIe NVMe SSD (Up to 4TB)")))
                        .storageGb())
                .isEqualTo(512);
    }

    @Test
    void ryzenX3dIsReadAsTheCpu() {
        assertThat(config("PC Gaming (Ryzen 7 9800X3D/ 32GB/ 1TB SSD/ RTX 5070)")
                        .cpu())
                .isEqualTo("r7-9800x3d");
        assertThat(ProductConfig.cpuLabel("r7-9800x3d")).isEqualTo("Ryzen 7 9800X3D");
    }
}
