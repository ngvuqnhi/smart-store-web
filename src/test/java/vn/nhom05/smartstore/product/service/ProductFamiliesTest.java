package vn.nhom05.smartstore.product.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import vn.nhom05.smartstore.product.dto.Offer;
import vn.nhom05.smartstore.product.dto.ProductVariant;
import vn.nhom05.smartstore.product.repository.CatalogRepository;
import vn.nhom05.smartstore.product.repository.CatalogRepository.CategoryRow;
import vn.nhom05.smartstore.product.repository.CatalogRepository.IndexRow;
import vn.nhom05.smartstore.product.repository.CatalogRepository.SpecValue;

class ProductFamiliesTest {
    private static final String NAME = "Laptop Orion X140 (i7-13620H / %sGB / %s SSD / RTX 4050 6GB / 14 inch)";

    @Test
    void siblingsKeepSeparateCardsAndOnlyTheirOwnSuppliersEvenWithBadUpstreamGroup() {
        var repository = mock(CatalogRepository.class);
        when(repository.categories()).thenReturn(List.of(new CategoryRow(1, null, "laptop", "Laptop")));
        when(repository.indexRows())
                .thenReturn(List.of(
                        row(1, NAME.formatted(16, "512GB"), 1),
                        row(2, NAME.formatted(16, "512GB"), 2),
                        row(3, NAME.formatted(32, "512GB"), 2),
                        row(4, NAME.formatted(32, "1TB"), 3),
                        row(5, "Laptop Orion X140", 4),
                        row(6, NAME.formatted(32, "512GB").replace("4050", "4060"), 5)));
        var s = new CatalogIndex(repository).get();
        assertThat(s.sameFamily(1)).containsExactlyInAnyOrder(1L, 2L, 3L, 4L);
        assertThat(s.sameModel(1)).containsExactlyInAnyOrder(1L, 2L);
        assertThat(s.sameModel(3)).containsExactly(3L);
        assertThat(s.sameModel(4)).containsExactly(4L);
        assertThat(s.variantCount(1)).isEqualTo(3);
        assertThat(s.byKey().get(1L).retailerCount()).isEqualTo(2);
        assertThat(s.byKey().get(3L).retailerCount()).isEqualTo(1);
        assertThat(s.byKey().get(3L).shownPrice()).isEqualByComparingTo("3");
    }

    @Test
    void changingModelCpuGpuOrConditionDoesNotCreateSiblings() {
        var repository = mock(CatalogRepository.class);
        when(repository.categories()).thenReturn(List.of(new CategoryRow(1, null, "laptop", "Laptop")));
        when(repository.indexRows())
                .thenReturn(List.of(
                        row(1, NAME.formatted(16, "512GB"), 1),
                        row(2, NAME.formatted(32, "512GB").replace("X140", "X150"), 2),
                        row(3, NAME.formatted(32, "512GB").replace("X140", "X140 Pro"), 3),
                        row(4, NAME.formatted(32, "512GB").replace("13620H", "13700H"), 4),
                        row(5, NAME.formatted(32, "512GB") + " - máy cũ", 5),
                        row(6, NAME.formatted(32, "512GB").replace("4050", "4060"), 6)));
        var s = new CatalogIndex(repository).get();
        assertThat(s.sameFamily(1)).containsExactly(1L);
        assertThat(s.variantCount(1)).isEqualTo(1);
    }

    private IndexRow row(long key, String name, long retailer) {
        return new IndexRow(
                key,
                name,
                "Orion",
                1L,
                null,
                BigDecimal.valueOf(key),
                BigDecimal.valueOf(key),
                1,
                true,
                Instant.EPOCH,
                new long[] {retailer},
                100L);
    }

    @Test
    void phoneStorageVersionsBecomeVariantsWithoutLosingCrossRetailerPrices() {
        var repository = mock(CatalogRepository.class);
        when(repository.categories()).thenReturn(List.of(new CategoryRow(2, null, "mobile_phones", "Điện thoại")));
        when(repository.indexRows())
                .thenReturn(List.of(
                        phone(11, "iPhone 17e 256GB | Chính hãng", 1, 200L),
                        phone(12, "Điện thoại iPhone 17e 256GB - Chính hãng VN/A", 2, 200L),
                        phone(13, "iPhone 17e 512GB | Chính hãng", 1, 201L),
                        phone(14, "Điện thoại iPhone 17e Chính hãng", 3, 201L)));
        var index = new CatalogIndex(repository);
        var s = index.get();
        assertThat(s.sameFamily(11)).containsExactlyInAnyOrder(11L, 13L);
        assertThat(s.sameFamily(12)).containsExactlyInAnyOrder(11L, 13L);
        assertThat(s.sameModel(11)).containsExactlyInAnyOrder(11L, 12L);
        assertThat(s.sameModel(13)).containsExactly(13L);
        assertThat(s.variantCount(12)).isEqualTo(2);

        when(repository.offersOfProducts(any()))
                .thenReturn(List.of(offer(11, 1, "20990000"), offer(12, 2, "20490000"), offer(13, 1, "26990000")));
        var variants = new ProductVariants(repository, index).of(12);
        assertThat(variants).extracting(ProductVariant::label).containsExactly("Lưu trữ 256 GB", "Lưu trữ 512 GB");
        assertThat(variants.getFirst().selected()).isTrue();
        assertThat(variants.getFirst().productId()).isEqualTo("12");
        assertThat(variants.getFirst().retailerCount()).isEqualTo(2);
        assertThat(variants.getFirst().bestOffer().price()).isEqualByComparingTo("20490000");
        assertThat(variants.get(1).productId()).isEqualTo("13");
    }

    @Test
    void variantLabelsUseOnlyCapacitiesEveryVersionStates() {
        var key = ProductFamilies.variantKey(List.of(
                new ProductConfig(null, 256, null), new ProductConfig(8, 128, null), new ProductConfig(8, 256, null)));
        assertThat(key.apply(new ProductConfig(8, 128, null))).isEqualTo(new ProductConfig(null, 128, null));
        assertThat(key.apply(new ProductConfig(null, 256, null))).isEqualTo(key.apply(new ProductConfig(8, 256, null)));
        var laptop = ProductFamilies.variantKey(
                List.of(new ProductConfig(16, 512, "i7-13620h"), new ProductConfig(32, 1024, "i7-13620h")));
        assertThat(laptop.apply(new ProductConfig(16, 512, "i7-13620h"))).isEqualTo(new ProductConfig(16, 512, null));
        var sizes = ProductFamilies.variantKey(
                List.of(new ProductConfig(8, 64, null, 65.0, null), new ProductConfig(8, 64, null, 75.0, null)));
        assertThat(sizes.apply(new ProductConfig(8, 64, null, 65.0, null)))
                .isEqualTo(new ProductConfig(null, null, null, 65.0, null));
    }

    @Test
    void sameRetailerDuplicatesWithSpacingDifferencesStayOneCard() {
        var repository = mock(CatalogRepository.class);
        when(repository.categories()).thenReturn(List.of(new CategoryRow(2, null, "laptop", "Laptop")));
        String name = "Apple MacBook Pro M2 13.3 inch (8CPU / 10GPU/ %s)";
        when(repository.indexRows())
                .thenReturn(List.of(
                        phone(21, name.formatted("16GB/ 512GB"), 16, 301L),
                        phone(22, name.formatted("16GB/ 512GB"), 16, 302L),
                        phone(23, name.formatted("16GB/ 512GB"), 16, 303L),
                        phone(24, name.formatted("16GB/ 512GB").replace("8CPU / ", "8CPU/ "), 16, 304L),
                        phone(25, name.formatted("16GB/ 1TB"), 16, 305L)));
        var s = new CatalogIndex(repository).get();
        assertThat(s.sameModel(24)).containsExactlyInAnyOrder(21L, 22L, 23L, 24L);
        assertThat(s.sameModel(25)).containsExactly(25L);
        assertThat(s.variantCount(21)).isEqualTo(2);
    }

    private IndexRow phone(long key, String name, long retailer, Long group) {
        return new IndexRow(
                key,
                name,
                "Apple",
                2L,
                null,
                BigDecimal.valueOf(key),
                BigDecimal.valueOf(key),
                1,
                true,
                Instant.EPOCH,
                new long[] {retailer},
                group);
    }

    private Offer offer(long product, long retailer, String price) {
        return new Offer(
                "o" + product,
                Long.toString(product),
                Long.toString(retailer),
                "Nhà bán " + retailer,
                new BigDecimal(price),
                null,
                "IN_STOCK",
                "https://example.com/" + product,
                "2026-11-01T00:00:00Z",
                true,
                false);
    }

    @Test
    void screenSizesBecomeVariantsEvenWhenTheModelCodeCarriesTheSize() {
        var repository = mock(CatalogRepository.class);
        when(repository.categories()).thenReturn(List.of(new CategoryRow(3, null, "monitor", "Màn hình")));
        when(repository.indexRows())
                .thenReturn(List.of(
                        item(31, "Màn hình Dell P2422H (23.8 inch/FHD/IPS/60Hz)", "Dell", 3, 1, 400L),
                        item(32, "Màn hình Dell P2422H 24 inch", "Dell", 3, 2, 400L),
                        item(33, "Màn hình Dell P2722H (27 inch/FHD/IPS/60Hz)", "Dell", 3, 1, 401L),
                        item(34, "Màn hình Dell P2722H 27 inch", "Dell", 3, 2, 401L),
                        item(35, "Màn hình MSI PRO MP251 E14L (24.5 inch/FHD/IPS/144Hz)", "MSI", 3, 1, 402L),
                        item(36, "Màn hình MSI PRO MP275 E14L 27 inch", "MSI", 3, 2, 402L),
                        item(37, "Màn hình Gigabyte GS24F14 (23.8 inch/FHD/144Hz)", "Gigabyte", 3, 1, null),
                        item(38, "Màn hình Gigabyte GS25F14 (24.5 inch/FHD/144Hz)", "Gigabyte", 3, 1, null),
                        item(
                                39,
                                "Màn hình gaming Xiaomi G34WQi 2026 (32Inch/ UWQHD (3440x1440))",
                                "Xiaomi",
                                3,
                                1,
                                403L),
                        item(40, "Màn hình Gaming Xiaomi G34WQI 2026 34 inch", "Xiaomi", 3, 2, 403L)));
        var index = new CatalogIndex(repository);
        var s = index.get();
        assertThat(s.sameFamily(32)).containsExactlyInAnyOrder(31L, 33L);
        assertThat(s.sameModel(32)).containsExactlyInAnyOrder(31L, 32L);
        assertThat(s.sameModel(35)).containsExactly(35L);
        assertThat(s.sameModel(36)).containsExactly(36L);
        assertThat(s.sameModel(39)).containsExactlyInAnyOrder(39L, 40L);
        assertThat(s.sameFamily(37)).containsExactlyInAnyOrder(37L, 38L);
        assertThat(s.variantCount(37)).isEqualTo(2);

        when(repository.offersOfProducts(any()))
                .thenReturn(List.of(
                        offer(31, 1, "4290000"), offer(32, 2, "4190000"),
                        offer(33, 1, "6290000"), offer(34, 2, "6490000")));
        var variants = new ProductVariants(repository, index).of(32);
        assertThat(variants).extracting(ProductVariant::label).containsExactly("23.8 inch", "27 inch");
        assertThat(variants.getFirst().productId()).isEqualTo("32");
        assertThat(variants.getFirst().retailerCount()).isEqualTo(2);
        assertThat(variants.get(1).productId()).isEqualTo("33");
        assertThat(variants.get(1).retailerCount()).isEqualTo(2);
        assertThat(variants.get(1).bestOffer().sourceUrl()).isEqualTo("https://example.com/33");
    }

    @Test
    void watchCaseSizesBecomeVariantsButGpsAndCellularStayApart() {
        var repository = mock(CatalogRepository.class);
        when(repository.categories()).thenReturn(List.of(new CategoryRow(5, null, "wearable", "Đồng hồ")));
        when(repository.indexRows())
                .thenReturn(List.of(
                        item(51, "Apple Watch Series 11 GPS 42mm Vỏ Nhôm Dây cao su", "Apple", 5, 1, null),
                        item(52, "Apple Watch Series 11 GPS 46mm Vỏ Nhôm Dây cao su", "Apple", 5, 1, 700L),
                        item(53, "Apple Watch Series 11 GPS 42mm Vỏ Nhôm Dây cao su", "Apple", 5, 2, 700L),
                        item(54, "Apple Watch Series 11 GPS 5G 46mm Vỏ Nhôm Dây cao su", "Apple", 5, 1, null)));
        var index = new CatalogIndex(repository);
        var s = index.get();
        assertThat(s.sameFamily(51)).containsExactlyInAnyOrder(51L, 52L, 53L);
        assertThat(s.sameModel(52)).containsExactly(52L);
        assertThat(s.sameModel(53)).containsExactlyInAnyOrder(51L, 53L);
        assertThat(s.sameFamily(54)).containsExactly(54L);

        when(repository.offersOfProducts(any()))
                .thenReturn(List.of(offer(51, 1, "9990000"), offer(52, 1, "11990000"), offer(53, 2, "9790000")));
        var variants = new ProductVariants(repository, index).of(52);
        assertThat(variants).extracting(ProductVariant::label).containsExactly("42 mm", "46 mm");
        assertThat(variants.getFirst().retailerCount()).isEqualTo(2);
    }

    @Test
    void colorsBecomeVariantsAndListingsWithoutColorKeepComparingPrices() {
        var repository = mock(CatalogRepository.class);
        when(repository.categories()).thenReturn(List.of(new CategoryRow(6, null, "mouse", "Chuột")));
        String name = "Chuột không dây Logitech Pebble M350S (Bluetooth/Wireless/ %s)";
        when(repository.indexRows())
                .thenReturn(List.of(
                        item(61, name.formatted("Hồng"), "Logitech", 6, 1, null),
                        item(62, name.formatted("Trắng"), "Logitech", 6, 1, null),
                        item(63, name.formatted("Đen"), "Logitech", 6, 1, 800L),
                        item(64, "Chuột không dây Logitech Pebble M350S", "Logitech", 6, 2, 800L)));
        var index = new CatalogIndex(repository);
        var s = index.get();
        assertThat(s.sameFamily(61)).containsExactlyInAnyOrder(61L, 62L, 63L);
        // Cùng một chuột: nhà bán 2 không ghi màu so giá chung với mọi màu của nhà bán 1 (trang chi tiết hiện mỗi nhà
        // bán một dòng), còn chọn màu vẫn là các lựa chọn riêng.
        assertThat(s.sameModel(63)).containsExactlyInAnyOrder(61L, 62L, 63L, 64L);

        when(repository.offersOfProducts(any()))
                .thenReturn(List.of(offer(61, 1, "390000"), offer(63, 1, "390000"), offer(64, 2, "350000")));
        var variants = new ProductVariants(repository, index).of(61);
        assertThat(variants).extracting(ProductVariant::label).containsExactly("Đen", "Hồng", "Trắng");
        assertThat(variants.getFirst().retailerCount()).isEqualTo(2);
        assertThat(variants.getFirst().productId()).isEqualTo("63");
        assertThat(variants.get(1).selected()).isTrue();
        assertThat(variants.get(2).retailerCount()).isEqualTo(1);
    }

    @Test
    void tabletNetworksBecomeVariantsAndUnstatedListingsKeepComparingPrices() {
        var repository = mock(CatalogRepository.class);
        when(repository.categories()).thenReturn(List.of(new CategoryRow(4, null, "tablet", "Máy tính bảng")));
        when(repository.indexRows())
                .thenReturn(List.of(
                        item(41, "Samsung Galaxy Tab S11 Wifi 12GB 128GB", "Samsung", 4, 1, 500L),
                        item(42, "Máy tính bảng Samsung Galaxy Tab S11 (12GB/128GB)", "Samsung", 4, 2, 500L),
                        item(43, "Samsung Galaxy Tab S11 5G 12GB 128GB", "Samsung", 4, 1, 502L),
                        item(44, "Samsung Galaxy Tab S11 Wifi 12GB 256GB", "Samsung", 4, 1, 501L)));
        var index = new CatalogIndex(repository);
        var s = index.get();
        assertThat(s.sameFamily(41)).containsExactlyInAnyOrder(41L, 43L, 44L);
        assertThat(s.sameModel(41)).containsExactlyInAnyOrder(41L, 42L);
        assertThat(s.sameModel(43)).containsExactly(43L);

        when(repository.offersOfProducts(any()))
                .thenReturn(List.of(offer(41, 1, "20990000"), offer(42, 2, "20490000"), offer(43, 1, "24990000")));
        assertThat(new ProductVariants(repository, index).of(43))
                .extracting(ProductVariant::label)
                .containsExactly(
                        "Wi-Fi · RAM 12 GB · Lưu trữ 128 GB",
                        "Wi-Fi · RAM 12 GB · Lưu trữ 256 GB",
                        "5G · RAM 12 GB · Lưu trữ 128 GB");
    }

    @Test
    void skusOfOneModelLineBecomeVariantsEachLinkedToItsOwnCard() {
        var repository = mock(CatalogRepository.class);
        when(repository.categories())
                .thenReturn(List.of(new CategoryRow(5, null, "desktop_computers", "Máy tính để bàn")));
        String line = "PC Asus ExpertCenter S503MER-";
        when(repository.indexRows())
                .thenReturn(List.of(
                        item(61, line + "514400060W", "ASUS", 5, 15, 600L),
                        item(
                                62,
                                line + "514400060W (I5 14400/ 8GB/ 512GB SSD/ Wifi + BT/ Win11/ 2Y)",
                                "Asus",
                                5,
                                18,
                                600L),
                        item(63, line + "514400061W", "ASUS", 5, 15, 601L),
                        item(
                                64,
                                line + "514400061W (I5 14400/ 16GB/ 512GB SSD/ Wifi + BT/ Win11/ 2Y)",
                                "Asus",
                                5,
                                18,
                                601L),
                        item(
                                65,
                                line + "5144000040 (I5 14400/ 8GB/ 512GB SSD/ Wifi + BT/ NoOS/ 2Y)",
                                "Asus",
                                5,
                                18,
                                null),
                        item(
                                66,
                                line + "314100013W (I3 14100/ 8GB/ 512GB SSD/ Wifi + BT/ Win11/ 2Y)",
                                "Asus",
                                5,
                                18,
                                null),
                        item(67, "PC Asus ExpertCenter S501SER-514400056W", "ASUS", 5, 15, null)));
        var index = new CatalogIndex(repository);
        var s = index.get();
        assertThat(s.variantCount(61)).isEqualTo(4);
        assertThat(s.variantCount(67)).isEqualTo(1);
        assertThat(s.modelConfig(63))
                .extracting(ProductConfig::ramGb, ProductConfig::storageGb)
                .containsExactly(16, 512);

        when(repository.offersOfProducts(any()))
                .thenReturn(List.of(
                        offer(61, 15, "25490000"), offer(62, 18, "25990000"),
                        offer(63, 15, "29660000"), offer(64, 18, "29990000"),
                        offer(65, 18, "23990000"), offer(66, 18, "20990000")));
        var variants = new ProductVariants(repository, index).of(63);
        assertThat(variants)
                .extracting(ProductVariant::label)
                .containsExactly(
                        "Core i3-14100 · RAM 8 GB · Lưu trữ 512 GB",
                        "Core i5-14400 · RAM 8 GB · Lưu trữ 512 GB · 5144000040",
                        "Core i5-14400 · RAM 8 GB · Lưu trữ 512 GB · 514400060W",
                        "Core i5-14400 · RAM 16 GB · Lưu trữ 512 GB");
        assertThat(variants.get(3).selected()).isTrue();
        assertThat(variants.get(3).productId()).isEqualTo("63");
        assertThat(variants.get(2).productId()).isEqualTo("61");
        assertThat(variants.get(2).retailerCount()).isEqualTo(2);
    }

    @Test
    void sameSkuSoldWithMoreRamStaysASeparateVariant() {
        var repository = mock(CatalogRepository.class);
        when(repository.categories()).thenReturn(List.of(new CategoryRow(6, null, "laptop", "Laptop")));
        String line = "Laptop Acer Predator Helios Neo 16S PHN16S-I51-";
        when(repository.indexRows())
                .thenReturn(List.of(
                        item(
                                71,
                                line + "97T9 (Ultra 9-386H/ GeForce RTX 5070/ 16GB/ 512GB/ Windows 11)",
                                "Acer",
                                6,
                                16,
                                700L),
                        item(72, line + "97T9", "Acer", 6, 15, 700L),
                        item(
                                73,
                                line + "97T9 – 32GB (Ultra 9-386H/ GeForce RTX 5070/ 32GB/ 512GB/ Windows 11)",
                                "Acer",
                                6,
                                16,
                                701L),
                        item(74, line + "97T9", "Acer", 6, 15, 701L),
                        item(
                                75,
                                line + "98CX (Ultra 9-386H/ GeForce RTX 5060/ 16GB/ 512GB/ Windows 11)",
                                "Acer",
                                6,
                                16,
                                null)));
        var index = new CatalogIndex(repository);
        when(repository.offersOfProducts(any())).thenReturn(List.of());
        assertThat(new ProductVariants(repository, index).of(72))
                .extracting(ProductVariant::label, ProductVariant::selected)
                .containsExactly(
                        tuple("RTX 5060 · RAM 16 GB · Lưu trữ 512 GB", false),
                        tuple("RTX 5070 · RAM 16 GB · Lưu trữ 512 GB", true),
                        tuple("RTX 5070 · RAM 32 GB · Lưu trữ 512 GB", false));
    }

    @Test
    void skuLabelsFallBackToTheRetailersCpuAndGraphicsSpecs() {
        var repository = mock(CatalogRepository.class);
        when(repository.categories()).thenReturn(List.of(new CategoryRow(6, null, "laptop", "Laptop")));
        when(repository.indexRows())
                .thenReturn(List.of(
                        item(81, "Laptop Acer Gaming Nitro ProPanel ANV15-52-59RR", "Acer", 6, 15, null),
                        item(82, "Laptop Acer Gaming Nitro ProPanel ANV15-52-72BM", "Acer", 6, 15, null),
                        item(83, "Laptop Acer Gaming Nitro ProPanel ANV15-52-50RB", "Acer", 6, 15, null)));
        when(repository.filterSpecs(any()))
                .thenReturn(List.of(
                        new SpecValue(81, "Dung lượng RAM", "16GB"),
                        new SpecValue(81, "Ổ cứng", "512GB"),
                        new SpecValue(81, "cpu", "Intel Core 5 210H (8 lõi / 12 luồng)"),
                        new SpecValue(81, "vga", "NVIDIA GeForce RTX 4050 6 GB GDDR6 VRAM"),
                        new SpecValue(82, "Dung lượng RAM", "16GB"),
                        new SpecValue(82, "Ổ cứng", "512GB"),
                        new SpecValue(82, "cpu", "Intel Core 7-240H (10 lõi / 16 luồng)"),
                        new SpecValue(82, "vga", "NVIDIA GeForce RTX 5050 8GB"),
                        new SpecValue(83, "Dung lượng RAM", "16GB"),
                        new SpecValue(83, "Ổ cứng", "512GB"),
                        new SpecValue(83, "cpu", "Intel Core 5 210H (8 lõi / 12 luồng)"),
                        new SpecValue(83, "vga", "NVIDIA GeForce RTX 5050")));
        when(repository.offersOfProducts(any())).thenReturn(List.of());
        var index = new CatalogIndex(repository);
        assertThat(index.get().byKey().get(81L).config().cpu()).isNull();
        assertThat(new ProductVariants(repository, index).of(81))
                .extracting(ProductVariant::label)
                .containsExactly("Core 5 210H · RTX 4050", "Core 5 210H · RTX 5050", "Core 7 240H · RTX 5050");
    }

    private IndexRow item(long key, String name, String brand, long category, long retailer, Long group) {
        return new IndexRow(
                key,
                name,
                brand,
                category,
                null,
                BigDecimal.valueOf(key),
                BigDecimal.valueOf(key),
                1,
                true,
                Instant.EPOCH,
                new long[] {retailer},
                group);
    }

    @Test
    void gpuNamesAreGraphicsModelsWrittenOneWay() {
        assertThat(ProductFamilies.gpu("Laptop MSI (i5-12450H/ 16GB/ 512GB/ RTX 3060 6GB)"))
                .isEqualTo("rtx 3060");
        assertThat(ProductFamilies.gpu("PC Gaming (R5 7500F/ 16GB/ RTX3060 8GB)"))
                .isEqualTo("rtx 3060");
        assertThat(ProductFamilies.gpu("VGA Sparkle Intel Arc A380 ELF 6Gb/GDDR6"))
                .isEqualTo("arc a380");
        assertThat(ProductFamilies.gpu("Card màn hình Gigabyte RTX 4060 Ti 8GB"))
                .isEqualTo("rtx 4060ti");
        assertThat(ProductFamilies.gpu("VGA ASUS Dual GTX 1660S 6GB")).isEqualTo("gtx 1660super");
        assertThat(ProductFamilies.gpu("VGA MSI GTX 1660 SUPER 6GB")).isEqualTo("gtx 1660super");
        assertThat(ProductFamilies.gpu("Quạt tản nhiệt ARCTIC P12 120mm")).isNull();
        assertThat(ProductFamilies.gpu("Tản nhiệt nước ARCTIC Liquid Freezer III 240"))
                .isNull();
        assertThat(ProductFamilies.gpu("Mac mini M4 (10CPU/ 10 GPU/ 16GB/ 1TB)"))
                .isNull();
        assertThat(ProductFamilies.gpu("MacBook Air M4 15 inch 2025 10CPU 10GPU 16GB 256GB"))
                .isNull();
    }
}
