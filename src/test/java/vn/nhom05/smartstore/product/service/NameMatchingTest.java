package vn.nhom05.smartstore.product.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import vn.nhom05.smartstore.product.repository.CatalogRepository;
import vn.nhom05.smartstore.product.repository.CatalogRepository.IndexRow;

/** Gom theo tên và mã máy khi pipeline chưa gom được; các ca lấy từ dữ liệu thật ngày 18/12/2026. */
class NameMatchingTest {
    private static final long CELLPHONES = 15;
    private static final long HOANG_HA = 13;
    private static final long PHUC_ANH = 18;
    private static final long PHONG_VU = 16;
    private static final long FPT = 17;
    private static final long THUAN = 14;

    @Test
    void theSamePhoneAtThreeRetailersIsOneModelAndColorsOfOneRetailerStayTogether() {
        var s = index(
                row(1, "iPhone 17 Pro Max 256GB | Chính hãng", "Apple", CELLPHONES, null),
                row(2, "iPhone 17 Pro Max 256GB - Chính hãng Apple Việt Nam", "", HOANG_HA, null),
                row(3, "Điện thoại Apple iPhone 17 Pro Max (256GB/ Cam vũ trụ)", "Apple", PHUC_ANH, null),
                row(4, "Điện thoại Apple iPhone 17 Pro Max (256GB/ Bạc)", "Apple", PHUC_ANH, null),
                row(5, "iPhone 17 Pro Max 512GB | Chính hãng", "Apple", CELLPHONES, null));
        assertThat(s.sameModel(1)).containsExactlyInAnyOrder(1L, 2L, 3L, 4L);
        assertThat(s.sameModel(5)).containsExactly(5L);
    }

    @Test
    void aListingTheGoldPipelinePutInAnotherGroupJoinsByItsSkuCode() {
        var s = index(
                row(
                        1,
                        "Laptop HP 14-hc0028TU - D72BJPA (Ultra 5-225U/ 16GB/ 512GB/ Win 11 Home SL)",
                        "HP",
                        PHUC_ANH,
                        7L),
                row(
                        2,
                        "Laptop HP 14 hc0028TU D72BJPA (Ultra 5 225U/ 16GB/ 512GB SSD/ 14 inch FHD)",
                        "HP",
                        PHONG_VU,
                        7L),
                row(3, "HP 14-hc0028TU Ultra 5 225U (D72BJPA)", "HP", FPT, 8L));
        assertThat(s.sameModel(3)).containsExactlyInAnyOrder(1L, 2L, 3L);
    }

    @Test
    void differentModelCodesInBracketsAreDifferentProducts() {
        var s = index(
                row(1, "Smart Tivi LG UHD 4K 50 inch 2026 (50NU805BPSC)", "LG", CELLPHONES, null),
                row(2, "Smart Tivi LG UHD 4K 50 inch 2026 (50NU855BPSA)", "LG", PHONG_VU, null));
        assertThat(s.sameModel(1)).containsExactly(1L);
    }

    @Test
    void aSharedSkuSuffixOrLineCodeDoesNotMergeDifferentMachines() {
        var s = index(
                row(
                        1,
                        "Laptop Asus Zenbook 14 UX3480QA-U1078W (Snapdragon X/ 16GB/ 512GB SSD)",
                        "Asus",
                        PHUC_ANH,
                        null),
                row(2, "Asus Zenbook 14 UX3480KA-U1078W R7 AI 345", "Asus", FPT, null),
                row(3, "Laptop Dell 14 DC14255 71083617", "Dell", CELLPHONES, null),
                row(4, "Laptop Dell 14 DC14255 71100517 (Core 7 350/ 16GB/ 1TB SSD)", "Dell", PHUC_ANH, null),
                row(5, "Laptop Lenovo LOQ 15IPH11 83SL000LVN", "Lenovo", CELLPHONES, null),
                row(
                        6,
                        "Laptop Lenovo Legion Gaming 5 15IPH11 (Ultra 7 356H/ 16GB/ 512GB SSD)",
                        "Lenovo",
                        PHUC_ANH,
                        null));
        assertThat(s.sameModel(1)).containsExactly(1L);
        assertThat(s.sameModel(3)).containsExactly(3L);
        assertThat(s.sameModel(5)).containsExactly(5L);
    }

    @Test
    void specificationsAndCodesOfOtherProductsDoNotLinkListings() {
        var s = index(
                row(1, "Cạc mạng không dây Asus PCI-E PCE-AX3000 Tray (Chuẩn AX/ AX3000Mbps)", "Asus", PHUC_ANH, null),
                row(2, "Router WiFi 6 AX3000 ASUS RT-AX57", "Asus", CELLPHONES, null),
                row(
                        3,
                        "Bộ phận mở rộng Synology RX1223RP 12-bay SATA (dùng cho RS2423RP+, RS2423+)",
                        "Synology",
                        PHUC_ANH,
                        null),
                row(
                        4,
                        "Thiết bị lưu trữ Synology - Hộp ổ cứng gắn ngoài Rack 2U - RS2423RP+",
                        "Synology",
                        PHONG_VU,
                        null));
        assertThat(s.sameModel(1)).containsExactly(1L);
        assertThat(s.sameModel(3)).containsExactly(3L);
    }

    @Test
    void differentBrandsAndUsedUnitsAreNotMerged() {
        var s = index(
                row(1, "Mainboard ASRock A620AM-HVS DDR5", "", THUAN, null),
                row(2, "Mainboard MSI PRO A620AM-B EVO (AMD A620/ Socket AM5)", "MSI", PHUC_ANH, null),
                row(3, "Mainboard ASRock B650M Pro RS", "ASRock", PHONG_VU, null),
                row(4, "CPU Intel Core i5-9400F (Chưa Kèm Fan) (Đã qua sử dụng)", "Intel", THUAN, null),
                row(5, "CPU Intel Core i5-9400F (2.9 GHz - 4.1 GHz / 6 nhân)", "Intel", PHONG_VU, null));
        assertThat(s.sameModel(1)).containsExactly(1L);
        assertThat(s.sameModel(4)).containsExactly(4L);
    }

    @Test
    void usedUnitsAndCombosStayApartFromNewRetailUnits() {
        var s = index(
                row(1, "Máy in HP Laser 108a (4ZB79A) - Đã sử dụng", "HP", PHONG_VU, null),
                row(2, "Máy in HP Laser 108A 4ZB79A", "HP", CELLPHONES, null),
                row(
                        3,
                        "Máy in laser màu Brother HL-L3240CDW (A4/A5/ Đảo mặt/ USB/ LAN/ WIFI)",
                        "Brother",
                        PHUC_ANH,
                        null),
                row(4, "Máy in Laser màu đơn năng Brother HL-L3240CDW - Đã sử dụng", "Brother", PHONG_VU, null),
                row(5, "Máy in laser màu Brother HL-L3240CDW", "Brother", CELLPHONES, null),
                row(6, "Camera ip wifi imou Ranger IPC-A52P (3K 5MP/ Quay quét)", "Imou", PHUC_ANH, null),
                row(7, "Combo Camera IP IMOU IPC-A52P AI/3K/5MP + Thẻ nhớ 32GB", "Imou", PHONG_VU, null));
        assertThat(s.sameModel(1)).containsExactly(1L);
        assertThat(s.sameModel(3)).containsExactlyInAnyOrder(3L, 5L);
        assertThat(s.sameModel(6)).containsExactly(6L);
    }

    @Test
    void samsungSkusOfEachColorAreOnePhoneButStorageStaysApart() {
        var s = index(
                row(
                        1,
                        "Điện thoại Samsung Galaxy A27 5G (6GB/128GB) (Dark Blue) (SM-A276BZBDXXV)",
                        "Samsung",
                        PHONG_VU,
                        null),
                row(
                        2,
                        "Điện thoại Samsung Galaxy A27 5G (6GB/128GB) (Black) (SM-A276BZKDXXV)",
                        "Samsung",
                        PHONG_VU,
                        null),
                row(3, "Điện thoại Samsung Galaxy A27 5G (6GB/ 128Gb/ Xanh Dương)", "Samsung", PHUC_ANH, null),
                row(4, "Samsung Galaxy A27 5G 6GB 128GB", "", CELLPHONES, null),
                row(
                        5,
                        "Điện thoại Samsung Galaxy A57 5G (8GB/128GB) (Awesome Navy) (SM-A576BDBQXXV)",
                        "Samsung",
                        PHONG_VU,
                        null),
                row(6, "Samsung Galaxy A57 8GB 256GB", "", CELLPHONES, null));
        assertThat(s.sameModel(1)).containsExactlyInAnyOrder(1L, 2L, 3L, 4L);
        assertThat(s.sameModel(5)).containsExactly(5L);
    }

    @Test
    void phonesWrittenWithAJoinedRamAndStorageListMatchOtherRetailers() {
        var s = index(
                row(1, "Samsung Galaxy A07 4GB 128GB", "Samsung", CELLPHONES, null),
                row(2, "Điện thoại Samsung Galaxy A07 4GB/128GB", "Samsung", PHONG_VU, null),
                row(3, "HONOR 600S 5G 6GB 128GB", "HONOR", CELLPHONES, null),
                row(4, "Điện thoại Honor 600s 5G 6GB/128GB", "HONOR", HOANG_HA, null));
        assertThat(s.sameModel(1)).containsExactlyInAnyOrder(1L, 2L);
        assertThat(s.sameModel(3)).containsExactlyInAnyOrder(3L, 4L);
    }

    @Test
    void sizePrefixedModelCodesWithOneLetterTellModelsApart() {
        var s = index(
                row(1, "Google Tivi TCL QLED 4K 75 inch 2024 (75C655)", "TCL", CELLPHONES, null),
                row(2, "Google Tivi TCL QLED 4K 75 inch 2024 (75C69B)", "TCL", CELLPHONES, null),
                row(3, "Google Tivi TCL AI QLED 4K 75 inch 75C69B", "TCL", PHUC_ANH, null),
                row(4, "Google Tivi QLED TCL 4K 75 inch 75C69B", "TCL", PHONG_VU, null));
        assertThat(s.sameModel(1)).containsExactly(1L);
        assertThat(s.sameModel(2)).containsExactlyInAnyOrder(2L, 3L, 4L);
    }

    @Test
    void namesKeepCapacityAndDropShopWording() {
        var matching = new NameMatching(java.util.Set.of("apple", "msi", "asrock"));
        var s = index(
                row(1, "Điện thoại Apple iPhone 17 Pro Max (256GB/ Xanh đậm)", "Apple", PHUC_ANH, null),
                row(2, "iPhone 17 Pro Max 256GB - Chính hãng Apple Việt Nam", "", HOANG_HA, null),
                row(3, "Mainboard ASRock A620AM-HVS DDR5", "", THUAN, null));
        assertThat(matching.key(s.byKey().get(1L))).isEqualTo("iphone 17 pro max|256gb");
        assertThat(matching.key(s.byKey().get(2L))).isEqualTo("iphone 17 pro max|256gb");
        assertThat(matching.brandOf(s.byKey().get(3L))).isEqualTo("asrock");
        assertThat(NameMatching.transitions("AX3000")).isEqualTo(1);
        assertThat(NameMatching.transitions("D72BJPA")).isEqualTo(2);
    }

    private static CatalogIndex.Snapshot index(IndexRow... rows) {
        CatalogRepository repository = mock(CatalogRepository.class);
        when(repository.indexRows()).thenReturn(List.of(rows));
        return new CatalogIndex(repository).get();
    }

    private static IndexRow row(long key, String name, String brand, long retailer, Long group) {
        return new IndexRow(
                key,
                name,
                brand,
                null,
                null,
                BigDecimal.TEN,
                BigDecimal.TEN,
                1,
                true,
                Instant.EPOCH,
                new long[] {retailer},
                group);
    }
}
