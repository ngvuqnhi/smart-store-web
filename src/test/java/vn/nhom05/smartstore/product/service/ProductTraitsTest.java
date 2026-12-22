package vn.nhom05.smartstore.product.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

class ProductTraitsTest {
    private static Map<String, String> traits(String name, String category) {
        return ProductTraits.of(name, category, ProductConfig.of(SpecMatch.compact(name), Map.of()), null);
    }

    @Test
    void theEarliestProductWordDecidesTheKind() {
        assertThat(traits("Ốp lưng điện thoại iPhone 16 Pro Max", "Phụ kiện")).containsEntry("type", "op-lung");
        assertThat(traits("Thiết bị ghi hình/ Webcam Rapoo C260 1080P", "Linh kiện máy tính"))
                .containsEntry("type", "camera");
        assertThat(traits("Giá treo màn hình North Bayou F80", "Màn hình")).containsEntry("type", "gia-treo");
        assertThat(traits("Ổ cứng SSD Samsung 990 Pro 1TB", "Thiết bị lưu trữ")).containsEntry("type", "ssd");
    }

    @Test
    void phonesNamedByBrandTakeTheirKindFromTheCategory() {
        assertThat(traits("Samsung Galaxy S25 Ultra 5G 12GB 256GB", "Điện thoại"))
                .containsEntry("type", "dien-thoai")
                .containsEntry("network", "5G")
                .containsEntry("ram", "12")
                .containsEntry("storage", "256");
        assertThat(traits("Samsung Galaxy S25 Ultra", "Phụ kiện")).doesNotContainKey("type");
        assertThat(traits("Máy tính bảng Lenovo Idea Tab Pro", "Phụ kiện")).containsEntry("type", "may-tinh-bang");
        assertThat(traits("Máy tính PAWS DESIGNER 67 (Core i5 14600K/B760/32GB)", "Máy tính để bàn"))
                .containsEntry("type", "pc");
    }

    @Test
    void monitorsAndTvsExposeScreenTraits() {
        assertThat(traits("Màn hình LCD LG 27'' 27GS60QC-B (2560x1440/ VA/ 180Hz/ 1ms)", "Màn hình"))
                .containsEntry("resolution", "2k")
                .containsEntry("panel", "va")
                .containsEntry("refresh", "180")
                .containsEntry("screen", "27");
        assertThat(traits("Smart Tivi Neo QLED Samsung 4K 65 inch QA65QN90D", "Tivi"))
                .containsEntry("type", "tivi")
                .containsEntry("resolution", "4k")
                .containsEntry("panel", "mini-led")
                .containsEntry("screen", "65");
        assertThat(traits("Laptop ASUS Zenbook 14 OLED 2.8K", "Laptop")).doesNotContainEntry("resolution", "8k");
    }

    @Test
    void componentTraitsOnlyApplyToTheirOwnKind() {
        assertThat(traits("Nguồn máy tính MSI MAG A650BN 650W 80 Plus Bronze", "Nguồn máy tính"))
                .containsEntry("watt", "650");
        assertThat(traits("Card màn hình MSI GeForce RTX 4060 VENTUS 2X 8G OC", "Card đồ họa"))
                .containsEntry("vram", "8");
        assertThat(traits("Mainboard ASUS PRIME B760M-A WIFI D4", "Bo mạch chủ"))
                .containsEntry("chipset", "b760")
                .containsEntry("formFactor", "m-atx");
        assertThat(traits("Tản nhiệt nước AIO Deepcool LE520", "Tản nhiệt CPU")).containsEntry("cooler", "nuoc");
        assertThat(traits("Ram PC Kingston Fury Beast 16GB DDR5 5600MHz", "RAM"))
                .containsEntry("ramType", "ddr5");
        assertThat(traits("Loa Bluetooth JBL Flip 6 30W", "Thiết bị âm thanh"))
                .containsEntry("connection", "khong-day")
                .doesNotContainKey("watt");
    }

    @Test
    void cpuLinesGroupModelCodes() {
        assertThat(ProductTraits.cpuLine("i5-13420h")).isEqualTo("core-i5");
        assertThat(ProductTraits.cpuLine("ultra7-155h")).isEqualTo("ultra-7");
        assertThat(ProductTraits.cpuLine("r7-7840hs")).isEqualTo("ryzen-7");
        assertThat(ProductTraits.cpuLine("rai9-365")).isEqualTo("ryzen-ai-9");
        assertThat(ProductTraits.cpuLine("apple-m4-pro")).isEqualTo("apple-m4-pro");
        assertThat(ProductTraits.cpuLineLabel("apple-m4-pro")).isEqualTo("Apple M4 PRO");
        assertThat(ProductTraits.cpuLineLabel("ultra-7")).isEqualTo("Core Ultra 7");
    }

    @Test
    void modelCodesAndSpellingVariantsDoNotMisreadTraits() {
        // "-HD-" là mã máy ViewSonic (màn Full HD), không phải độ phân giải HD.
        assertThat(traits("Màn hình ViewSonic VX2425-HD-PRO 24 inch IPS 180Hz", "Màn hình"))
                .doesNotContainEntry("resolution", "hd");
        assertThat(traits("Màn hình Dell 22 inch HD+ 1366x768", "Màn hình")).containsEntry("resolution", "hd");
        assertThat(traits("Tivi TCL Mini-LED 4K 65 inch 65C755", "Tivi")).containsEntry("panel", "mini-led");
        assertThat(traits("Bo mạch chủ ASUS ROG STRIX X870E-E GAMING WIFI", "Bo mạch chủ"))
                .containsEntry("chipset", "x870e");
        assertThat(traits("Mainboard MSI B650EM GAMING", "Bo mạch chủ"))
                .containsEntry("chipset", "b650e")
                .containsEntry("formFactor", "m-atx");
        assertThat(traits("Mainboard Gigabyte B760M DS3H DDR4", "Bo mạch chủ"))
                .containsEntry("chipset", "b760")
                .containsEntry("formFactor", "m-atx");
    }

    @Test
    void screenSizeFallsBackToTheSpecWhenTheNameHasNone() {
        String name = "Lenovo Idea Tab Wifi 8GB 128GB ZAFR0366VN - Kèm bút, ốp lưng";
        ProductConfig config = ProductConfig.of(SpecMatch.compact(name), Map.of());
        assertThat(ProductTraits.of(name, "Máy tính bảng", config, null, "11 inches"))
                .containsEntry("screen", "11");
        assertThat(ProductTraits.of(name, "Máy tính bảng", config, null, SpecMatch.compact("Từ 10 đến 11 inch")))
                .doesNotContainKey("screen");
        assertThat(ProductTraits.of(name, "Điện thoại", config, null, "trong 7.6 inches - ngoai 5.4 inches"))
                .doesNotContainKey("screen");
    }
}
