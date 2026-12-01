package vn.nhom05.smartstore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import vn.nhom05.smartstore.chatbot.provider.SampleChatProvider;
import vn.nhom05.smartstore.product.dto.Category;
import vn.nhom05.smartstore.product.dto.Offer;
import vn.nhom05.smartstore.product.dto.ProductCard;
import vn.nhom05.smartstore.product.dto.Spec;
import vn.nhom05.smartstore.product.repository.CatalogRepository;
import vn.nhom05.smartstore.product.service.CatalogIndex;
import vn.nhom05.smartstore.product.service.CatalogService;

/** Catalog đọc từ bản sao cấu trúc catalog production (db/dev/V5): khóa bigint, dữ liệu thô giống dữ liệu pipeline. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StorefrontTest {
    @Autowired
    MockMvc mvc;

    @Autowired
    CatalogService catalog;

    @Autowired
    CatalogIndex index;

    @Autowired
    JdbcTemplate db;

    @Autowired
    CatalogRepository catalogRepository;

    @Autowired
    SampleChatProvider chat;

    /** Mã sản phẩm đầu tiên khớp từ khóa (mã do pipeline cấp nên test không viết cứng). */
    String productId(String query) {
        return catalog.page(query, "", "featured", false, 0, 1)
                .items()
                .getFirst()
                .id();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/",
                "/products",
                "/products?category=2",
                "/products?category=1&sort=price-asc&inStock=true",
                "/products?category=none",
                "/products?q=laptop&page=5",
                "/categories",
                "/products/1",
                "/products/100",
                "/products/201",
                "/suppliers",
                "/suppliers/5",
                "/suppliers/compare",
                "/suppliers/compare?category=18",
                "/recommendations",
                "/login",
                "/register"
            })
    void rendersDatabaseBackedPages(String path) throws Exception {
        mvc.perform(get(path))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/html"))
                .andExpect(content().string(containsString("id=\"main-content\"")))
                .andExpect(content().string(not(containsString("th:replace"))));
    }

    @Test
    void interfaceHasNoSampleDataDisclaimers() throws Exception {
        // Giao diện không được ghi "dữ liệu mẫu/minh họa": khi nối Gold và AI thật thì không phải sửa lại chữ.
        // Dữ liệu seed (db/dev) được phép, vì nó sẽ được thay bằng dữ liệu thật.
        var phrases = List.of(
                "dữ liệu mẫu",
                "minh họa",
                "giả lập",
                "chưa nối",
                "chưa kết nối",
                "example.com",
                "trợ lý mẫu",
                "bản trải nghiệm",
                "demo");
        var offenders = new ArrayList<String>();
        for (String root : new String[] {"src/main/resources/templates", "src/main/resources/static/js"}) {
            try (var files = Files.walk(Path.of(root))) {
                for (var file : files.filter(Files::isRegularFile).toList()) {
                    String text = Files.readString(file).toLowerCase(Locale.ROOT);
                    for (String phrase : phrases) if (text.contains(phrase)) offenders.add(file + ": " + phrase);
                }
            }
        }
        assertThat(offenders).isEmpty();
    }

    @Test
    void searchIgnoresAccentsAndWordOrder() throws Exception {
        // Mỗi cấu hình là một sản phẩm, như pipeline đang tách.
        assertThat(catalog.page("Laptop Dell", "", "featured", false, 0, 24).items())
                .extracting(ProductCard::name)
                .containsExactlyInAnyOrder("Dell Latitude 7420 (16GB / 512GB)", "Dell Latitude 7420 (32GB / 1TB)");
        assertThat(catalog.page("dell laptop 32gb", "", "featured", false, 0, 24)
                        .total())
                .isEqualTo(1);
        assertThat(catalog.page("man hinh dell", "18", "featured", false, 0, 24).total())
                .isEqualTo(1);
        assertThat(catalog.page("cap sac", "", "featured", false, 0, 24).items())
                .extracting(ProductCard::name)
                .containsExactly("Cáp sạc USB-C 1m");
        assertThat(catalog.page("", "22", "featured", true, 0, 24).items()).isEmpty();
        mvc.perform(get("/products").param("q", "<script>alert(1)</script>"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("<script>alert(1)</script>"))));
    }

    @Test
    void categoriesUseVietnameseNamesAndIncludeUncategorizedProducts() {
        List<Category> categories = catalog.categories();
        assertThat(categories).extracting(Category::name).contains("Laptop", "Màn hình", "Chưa phân loại");
        // Danh mục không có sản phẩm (Chuột) và nhóm lớn (Máy tính) không nằm trong danh sách lọc.
        assertThat(categories).extracting(Category::name).doesNotContain("Chuột", "Máy tính");
        // Pipeline ghi trạng thái CONFIGURED_UNVERIFIED/UNKNOWN (không còn "active") và gắn sản phẩm thẳng vào danh mục
        // gốc không có cha (Màn hình, db/dev/V5_1): vẫn phải hiện để lọc, không được rơi vào "Chưa phân loại".
        assertThat(categories)
                .filteredOn(c -> c.id().equals("18"))
                .singleElement()
                .satisfies(c -> {
                    assertThat(c.name()).isEqualTo("Màn hình");
                    assertThat(c.parentId()).isNull();
                });
        assertThat(catalog.page("Dell P2723D", "", "featured", false, 0, 1)
                        .items()
                        .getFirst()
                        .categoryName())
                .isEqualTo("Màn hình");
        assertThat(catalog.page("", "none", "featured", false, 0, 24).items())
                .extracting(ProductCard::name)
                .containsExactlyInAnyOrder("Cáp sạc USB-C 1m", "Chuột Logitech M331 Silent Plus Đen");
        // Lọc theo nhóm lớn (Máy tính = 1) gồm cả laptop (2) và máy để bàn (3).
        var computers = catalog.page("", "1", "featured", false, 0, 100).items();
        assertThat(computers).extracting(ProductCard::categoryId).containsOnly("2", "3");
        assertThat(catalog.page("", "999", "featured", false, 0, 24).total()).isZero();
    }

    @Test
    void pagingAndSortingRunOnTheIndex() {
        var first = catalog.page("", "", "price-asc", false, 0, 5);
        var second = catalog.page("", "", "price-asc", false, 1, 5);
        // 20 sản phẩm mẫu + 2 sản phẩm cùng model ASUS TUF A16 kiểu dữ liệu thật (db/dev/V5_2), hiện thành một thẻ, + 4
        // tin màn hình VY249HGR và 2 tin chuột trùng tên (db/dev/V5_4), mỗi loại một thẻ.
        assertThat(first.total()).isEqualTo(23);
        assertThat(first.totalPages()).isEqualTo(5);
        assertThat(first.items()).hasSize(5);
        assertThat(second.items())
                .extracting(ProductCard::id)
                .doesNotContainAnyElementsOf(
                        first.items().stream().map(ProductCard::id).toList());
        var prices = catalog.page("", "", "price-asc", true, 0, 100).items().stream()
                .map(p -> p.bestOffer().price())
                .toList();
        assertThat(prices).isSortedAccordingTo(BigDecimal::compareTo);
        assertThat(catalog.page("", "", "featured", false, 9, 5).items()).isEmpty();
    }

    @Test
    void offersMapPipelineStockAndZeroPrices() {
        var product = catalog.product(productId("Dell Latitude 7420 16GB"));
        assertThat(product.offers()).hasSize(6);
        assertThat(product.bestOffer().available()).isTrue();
        // UNKNOWN và giá 0 (price_status ZERO) không bao giờ được tính là còn hàng/có giá.
        assertThat(product.offers())
                .filteredOn(o -> o.availability().equals("UNKNOWN"))
                .allMatch(o -> !o.available());
        assertThat(product.offers()).extracting(Offer::price).doesNotContain(BigDecimal.ZERO);
        assertThat(product.offers())
                .noneMatch(o -> o.price() != null && o.price().signum() == 0);
        // Thẻ ở trang danh sách không lấy giá thấp nhất là 0 của product_catalog_current.
        assertThat(catalog.page("Dell Latitude 7420 16GB", "", "featured", false, 0, 1)
                        .items()
                        .getFirst()
                        .bestOffer()
                        .price())
                .isPositive();
    }

    @Test
    void detailShowsReadableSpecsAndSafeDescription() {
        var laptop = catalog.product(productId("Dell Latitude 7420 16GB"));
        assertThat(laptop.specs())
                .extracting(Spec::name)
                .contains("Hệ điều hành", "Dung lượng RAM", "Ổ cứng")
                .doesNotContain("url_path", "small_image", "meta_title");
        assertThat(laptop.specs())
                .filteredOn(s -> s.name().equals("Dung lượng RAM"))
                .extracting(Spec::value)
                .containsExactly("16GB");
        // Thông số đã chuẩn hóa xếp trước thông số thô.
        assertThat(laptop.specs().getFirst().name()).isEqualTo("Hệ điều hành");
        assertThat(laptop.descriptionHtml()).contains("<ul>").doesNotContain("<script");
        var monitor = catalog.product(productId("Dell P2723D"));
        assertThat(monitor.specs()).contains(new Spec("Kích thước màn hình", "27 inch"));
    }

    @Test
    void indexRefreshPicksUpPipelineChanges() {
        String id = productId("Cáp sạc USB-C");
        db.update(
                "UPDATE public.products SET product_name='Cáp sạc Lightning 1m' WHERE product_key=?", Long.valueOf(id));
        try {
            index.refresh();
            assertThat(catalog.page("lightning", "", "featured", false, 0, 5).items())
                    .extracting(ProductCard::id)
                    .containsExactly(id);
        } finally {
            db.update(
                    "UPDATE public.products SET product_name='Cáp sạc USB-C 1m' WHERE product_key=?", Long.valueOf(id));
            index.refresh();
        }
    }

    @Test
    void supplierPageListsOnlyThatSuppliersOffers() {
        // FPT Shop (5) bán 19 sản phẩm mẫu; cáp USB-C chỉ có ở CellphoneS (1).
        var fpt = catalog.supplierOffers("5", 0, 30);
        assertThat(fpt.total()).isEqualTo(19);
        assertThat(fpt.items()).allMatch(row -> row.offer().supplierId().equals("5"));
        assertThat(fpt.items()).extracting(row -> row.productName()).doesNotContain("Cáp sạc USB-C 1m");
        assertThat(catalog.supplierOffers("1", 0, 30).items())
                .extracting(row -> row.productName())
                .contains("Cáp sạc USB-C 1m");
        assertThat(catalog.supplierOffers("5", 1, 10).items()).hasSize(9);
    }

    @Test
    void sameModelAtDifferentRetailersIsComparedByProductGroup() throws Exception {
        // Như dữ liệu thật: mỗi trang nhà bán là một sản phẩm với một listing, cùng model gom bằng product_group_key.
        var cellphones = catalog.product("201");
        assertThat(cellphones.offers())
                .extracting(Offer::supplierName)
                .containsExactly("Phúc Anh", "CellphoneS"); // giá tăng dần
        assertThat(cellphones.offers())
                .extracting(Offer::sourceUrl)
                .containsExactly(
                        "https://example.com/phucanh/asus-tuf-a16", "https://example.com/cellphones/asus-tuf-a16");
        assertThat(cellphones.bestOffer().supplierName()).isEqualTo("Phúc Anh");
        // observed_at hiển thị theo giờ Việt Nam.
        assertThat(cellphones.offers().getFirst().crawledLabel()).isEqualTo("20:30 · 01/11/2026");
        // Một model một thẻ (không lặp lại ở mỗi nhà bán): 2 nơi bán và giá tốt nhất của cả model.
        assertThat(catalog.page("TUF A16", "", "featured", false, 0, 10).items())
                .singleElement()
                .satisfies(card -> {
                    assertThat(card.retailerCount()).isEqualTo(2);
                    assertThat(card.bestOffer().price()).isEqualByComparingTo("35290000");
                });
        assertThat(catalog.featured(50))
                .filteredOn(card -> card.name().contains("FA607NUQ"))
                .hasSize(1);
        // Bảng so sánh: một dòng cho cả model, đủ chào bán của hai nhà bán.
        assertThat(catalog.comparison("2", 0, 100).items())
                .filteredOn(row -> row.product().name().contains("FA607NUQ"))
                .singleElement()
                .satisfies(row -> assertThat(row.offers())
                        .extracting(Offer::supplierName)
                        .containsExactly("Phúc Anh", "CellphoneS"));
        // Sản phẩm liên quan không lặp lại chính model đó.
        assertThat(catalog.related(cellphones, 20)).extracting(ProductCard::id).doesNotContain("201", "202");
        // Trang của Phúc Anh: khung giá là giá Phúc Anh; dòng CellphoneS dẫn tới trang sản phẩm CellphoneS trên web.
        mvc.perform(get("/products/202"))
                .andExpect(content().string(containsString("Giá tại Phúc Anh")))
                .andExpect(content().string(containsString("Đang xem")))
                .andExpect(content()
                        .string(containsString("href=\"/products/201\" title=\"Xem sản phẩm này tại CellphoneS\"")))
                .andExpect(content().string(not(containsString("Rẻ hơn tại"))))
                .andExpect(content().string(containsString("Ghi nhận lúc")))
                .andExpect(content().string(containsString("22:30 · 01/11/2026")));
        // Trang của CellphoneS: khung giá là giá CellphoneS (không phải giá tốt nhất của Phúc Anh), kèm gợi ý nơi rẻ
        // hơn.
        assertThat(cellphones.ownOffer().supplierName()).isEqualTo("CellphoneS");
        mvc.perform(get("/products/201"))
                .andExpect(content().string(containsString("Giá tại CellphoneS")))
                .andExpect(content().string(containsString("35.990.000 ₫")))
                .andExpect(content().string(containsString("Rẻ hơn tại ")))
                .andExpect(content()
                        .string(containsString("href=\"/products/202\" title=\"Xem sản phẩm này tại Phúc Anh\"")));
    }

    @Test
    void retailerDuplicatesShowAsOneProductWithOnePriceRowPerRetailer() throws Exception {
        // db/dev/V5_4: Phong Vũ đăng một màn hình thành ba SKU trùng tên (máy trưng bày), cùng nhóm với tin CellphoneS.
        assertThat(catalog.page("VY249HGR", "", "featured", false, 0, 10).items())
                .singleElement()
                .satisfies(card -> {
                    assertThat(card.retailerCount()).isEqualTo(2);
                    // Tin rẻ nhất (1.590.000) hết hàng: giá tốt nhất là tin mua được rẻ nhất.
                    assertThat(card.bestOffer().price()).isEqualByComparingTo("1690000");
                    // Tin Phong Vũ không có ảnh: thẻ mượn ảnh CellphoneS cùng model, bản thu nhỏ.
                    assertThat(card.imageUrl())
                            .isEqualTo("https://cdn2.cellphones.com.vn/358x/media/catalog/product/vy249hgr.png");
                });
        // Mỗi nhà bán một dòng: trang CellphoneS thấy tin Phong Vũ mua được rẻ nhất (213).
        assertThat(catalog.product("211").offers()).extracting(Offer::productId).containsExactly("213", "211");
        // Trang của một tin Phong Vũ khác (214): dòng Phong Vũ là chính tin đang xem.
        var demo = catalog.product("214");
        assertThat(demo.offers()).extracting(Offer::productId).containsExactly("211", "214");
        assertThat(demo.ownOffer().productId()).isEqualTo("214");
        assertThat(demo.images())
                .containsExactly("https://cdn2.cellphones.com.vn/x/media/catalog/product/vy249hgr.png");
        assertThat(catalog.comparison("18", 0, 100).items())
                .filteredOn(row -> row.product().name().contains("VY249HGR"))
                .singleElement()
                .satisfies(row ->
                        assertThat(row.offers()).extracting(Offer::productId).containsExactly("213", "211"));
        // Tin trùng tên chưa được pipeline gom nhóm cũng chỉ là một thẻ.
        assertThat(catalog.page("Logitech M331", "", "featured", false, 0, 10).items())
                .singleElement()
                .satisfies(card -> assertThat(card.bestOffer().price()).isEqualByComparingTo("289000"));
        mvc.perform(get("/products/213"))
                .andExpect(content().string(containsString("Giá tại Phong Vũ")))
                .andExpect(content().string(not(containsString("/products/212\""))));
    }

    @Test
    void relatedProductsArePricedLikeTheViewedOne() {
        var monitor = catalog.product("211");
        List<ProductCard> related = catalog.related(monitor, 10);
        assertThat(related).extracting(ProductCard::id).doesNotContain("211", "212", "213", "214");
        // Còn hàng trước, rồi giá gần nhất với giá đang xem.
        assertThat(related).isNotEmpty();
        var prices = related.stream()
                .filter(card -> card.bestOffer().available())
                .map(card -> Math.abs(Math.log(card.bestOffer().price().doubleValue() / 2290000)))
                .toList();
        assertThat(prices).isSorted();
    }

    @Test
    void misGroupedProductsAreSplitByModelCode() {
        // Nhóm gom nhầm (một nhà bán xuất hiện nhiều lần, như "HP EliteBook 6 G1i" trên dữ liệu thật): tách theo mã máy
        // trong tên; sản phẩm không có mã chung (Dell) hiển thị riêng với chào bán của chính nó.
        String dell = productId("Dell Latitude 7420 16GB"); // bán ở nhiều nhà, có cả Phúc Anh và CellphoneS
        int dellOffers = catalog.product(dell).offers().size();
        db.update("UPDATE public.products SET product_group_key=600 WHERE product_key=?", Long.valueOf(dell));
        try {
            index.refresh();
            assertThat(catalog.product("201").offers())
                    .extracting(Offer::supplierName)
                    .containsExactly("Phúc Anh", "CellphoneS");
            assertThat(catalog.product(dell).offers()).hasSize(dellOffers);
            assertThat(catalog.comparison("", 0, 100).items())
                    .filteredOn(row -> row.product().name().contains("FA607NUQ"))
                    .singleElement()
                    .satisfies(row -> assertThat(row.offers()).hasSize(2));
        } finally {
            db.update("UPDATE public.products SET product_group_key=NULL WHERE product_key=?", Long.valueOf(dell));
            index.refresh();
        }
    }

    @Test
    void priceSortUsesThePriceShownOnTheCard() {
        // VY249HGR: tin rẻ nhất 1.590.000 đã hết hàng, thẻ hiện 1.690.000. Chuột M331 còn hàng 1.650.000 phải đứng
        // trước khi
        // sắp giá tăng dần (trước đây sắp theo giá thấp nhất kể cả tin hết hàng).
        db.update("UPDATE public.product_listing_snapshots SET price=1650000 WHERE listing_observation_key IN (30015,"
                + " 30016)");
        try {
            index.refresh();
            List<String> names = catalog.page("", "", "price-asc", false, 0, 100).items().stream()
                    .map(ProductCard::name)
                    .toList();
            int mouse = indexOf(names, "M331");
            int monitor = indexOf(names, "VY249HGR");
            assertThat(mouse).isNotNegative().isLessThan(monitor);
            // Sắp hết hàng vẫn là còn hàng: lọc "Chỉ còn hàng" và giá tốt nhất đều tính tin LOW_STOCK.
            db.update("UPDATE public.product_listing_snapshots SET stock_status='LOW_STOCK', stock_quantity=NULL"
                    + " WHERE listing_observation_key IN (30015, 30016)");
            index.refresh();
            assertThat(catalog.page("M331", "", "featured", true, 0, 10).items())
                    .singleElement()
                    .satisfies(card -> assertThat(card.bestOffer().available()).isTrue());
        } finally {
            db.update("UPDATE public.product_listing_snapshots SET price=CASE listing_observation_key WHEN 30015 THEN"
                    + " 289000 ELSE 299000 END, stock_status='REPORTED', stock_quantity=9 WHERE"
                    + " listing_observation_key IN (30015, 30016)");
            index.refresh();
        }
    }

    private static int indexOf(List<String> names, String part) {
        for (int i = 0; i < names.size(); i++) if (names.get(i).contains(part)) return i;
        return -1;
    }

    @Test
    void sameModelWithDifferentRamIsNotComparedAcrossRetailers() {
        // Cùng product_group_key, mỗi nhà bán một tin, nhưng CellphoneS bán bản 32GB còn Phúc Anh bản 16GB: không so
        // giá
        // với nhau, giá bản 16GB không được hiện trên thẻ bản 32GB.
        db.update("UPDATE public.product_specifications SET raw_value='32GB' WHERE product_spec_key=90006");
        try {
            index.refresh();
            assertThat(catalog.product("201").offers())
                    .extracting(Offer::supplierName)
                    .containsExactly("CellphoneS");
            assertThat(catalog.product("202").offers())
                    .extracting(Offer::supplierName)
                    .containsExactly("Phúc Anh");
            assertThat(catalog.page("FA607NUQ", "", "featured", false, 0, 10).items())
                    .hasSize(2)
                    .allSatisfy(card -> assertThat(card.retailerCount()).isEqualTo(1));
            assertThat(catalog.comparison("", 0, 100).items())
                    .noneMatch(row -> row.product().name().contains("FA607NUQ"));
        } finally {
            db.update("UPDATE public.product_specifications SET raw_value='16GB' WHERE product_spec_key=90006");
            index.refresh();
        }
        // Cùng cấu hình (16GB) thì vẫn là một model ở hai nhà bán.
        assertThat(catalog.product("201").offers()).hasSize(2);
    }

    @Test
    void catalogStillLoadsWhenAProductInASplitGroupLosesItsRetailer() {
        // Nhóm phải tách (CellphoneS xuất hiện hai lần) có một sản phẩm mang mã máy riêng mà nhà bán duy nhất (Phúc
        // Anh)
        // bị tắt. Trước đây lần nạp ném NullPointerException và mọi trang cần chỉ mục trả 500.
        String dell = productId("Dell Latitude 7420 16GB");
        db.update("UPDATE public.products SET product_group_key=600 WHERE product_key=?", Long.valueOf(dell));
        db.update("UPDATE public.products SET product_name='Laptop Asus TUF Gaming A16 ZQ9988X (R7 170/ 16GB)'"
                + " WHERE product_key=202");
        db.update("UPDATE public.retailers SET is_active=false WHERE retailer_key=3");
        try {
            // refresh() giữ bản cũ khi lỗi nên phải nạp bằng một chỉ mục mới để thấy lỗi nếu có.
            assertThat(new CatalogIndex(catalogRepository).get().byKey()).containsKey(202L);
            index.refresh();
            assertThat(catalog.product("201").offers())
                    .extracting(Offer::supplierName)
                    .containsExactly("CellphoneS");
        } finally {
            db.update("UPDATE public.retailers SET is_active=true WHERE retailer_key=3");
            db.update("UPDATE public.products SET product_name='Laptop Asus TUF Gaming A16 FA607NUQ-RL007W"
                    + " (R7 170/ 16GB/ 512GB SSD/ RTX 4050)' WHERE product_key=202");
            db.update("UPDATE public.products SET product_group_key=NULL WHERE product_key=?", Long.valueOf(dell));
            index.refresh();
        }
    }

    @Test
    void listingsWithoutACurrentGoldObservationStillShowTheirLatestPrice() {
        // Như FPT Shop và Phong Vũ ngày 21/11: bản Gold đánh cả nguồn is_active=false và không có quan sát hiện hành,
        // nhưng sản phẩm vẫn bán trên sàn. Web vẫn hiện, giá/tình trạng lấy từ lần ghi nhận mới nhất kèm thời điểm.
        String id = productId("Cáp sạc USB-C");
        Offer before = catalog.product(id).offers().getFirst();
        db.update("UPDATE public.products SET is_active=false WHERE product_key=?", Long.valueOf(id));
        db.update("UPDATE public.product_listings SET is_active=false WHERE product_key=?", Long.valueOf(id));
        db.update(
                "UPDATE public.product_listing_snapshots SET is_current=false WHERE listing_key=?",
                Long.valueOf(before.id()));
        try {
            index.refresh();
            assertThat(catalog.page("cap sac", "", "featured", false, 0, 5).items())
                    .extracting(ProductCard::id)
                    .containsExactly(id);
            Offer after = catalog.product(id).offers().getFirst();
            assertThat(after.active()).isTrue();
            assertThat(after.price()).isEqualByComparingTo(before.price());
            assertThat(after.availability()).isEqualTo(before.availability());
            assertThat(after.crawledAt()).isEqualTo(before.crawledAt());
        } finally {
            db.update("UPDATE public.products SET is_active=true WHERE product_key=?", Long.valueOf(id));
            db.update("UPDATE public.product_listings SET is_active=true WHERE product_key=?", Long.valueOf(id));
            db.update(
                    "UPDATE public.product_listing_snapshots SET is_current=true WHERE listing_key=? AND crawl_batch_key='sample-current'",
                    Long.valueOf(before.id()));
            index.refresh();
        }
    }

    @Test
    void codedSpecsAreTranslatedAndMissingSpecsAreBorrowedFromTheSameModel() {
        // CellphoneS ghi thông số bằng mã: chỉ hiện mã có tên tiếng Việt, theo thứ tự cố định, giá trị đã làm sạch.
        var cellphones = catalog.product("201");
        assertThat(cellphones.specs())
                .containsExactly(
                        new Spec("CPU", "AMD Ryzen 7 170 (8 lõi / 16 luồng)"),
                        new Spec("Dung lượng RAM", "16GB"),
                        new Spec("Cổng kết nối", "1 x USB-C, 2 x USB-A, 1 x HDMI 2.1"),
                        new Spec("Bluetooth", "Bluetooth 5.3"),
                        new Spec("Khe đọc thẻ nhớ", "Có"));
        assertThat(cellphones.specsFrom()).isNull();
        // Mô tả trống: lấy "điểm nổi bật", đã làm sạch (giải mã &yacute;, bỏ script).
        assertThat(cellphones.descriptionHtml())
                .contains("<li>Hiệu năng xử lý mạnh mẽ</li>")
                .doesNotContain("script");
        // Phúc Anh (cùng model) không có thông số nào, như Phong Vũ trên dữ liệu thật: mượn của CellphoneS, ghi rõ
        // nguồn.
        var phucAnh = catalog.product("202");
        assertThat(phucAnh.specs()).isEqualTo(cellphones.specs());
        assertThat(phucAnh.specsFrom()).isEqualTo("CellphoneS");
    }

    @Test
    void categoriesWithTheSameVietnameseNameAreMerged() {
        // Như dữ liệu thật: danh mục gốc của nhà bán "monitor" trùng tên "Màn hình" với danh mục 18 (monitors).
        db.update("INSERT INTO public.categories (category_key, parent_category_key, category_code, category_name,"
                + " category_status) VALUES (950, NULL, 'monitor', 'monitor', 'UNKNOWN')");
        String cable = productId("Cáp sạc USB-C");
        db.update("UPDATE public.products SET category_key=950 WHERE product_key=?", Long.valueOf(cable));
        try {
            index.refresh();
            var monitors = catalog.categories().stream()
                    .filter(c -> c.name().equals("Màn hình"))
                    .toList();
            assertThat(monitors).singleElement().satisfies(c -> {
                assertThat(c.id()).isEqualTo("18");
                assertThat(c.productCount())
                        .isEqualTo(catalog.page("", "18", "featured", false, 0, 100)
                                .total());
            });
            // Lọc theo mục gộp ra sản phẩm của cả hai danh mục; mã cũ 950 vẫn dùng được.
            assertThat(catalog.page("", "18", "featured", false, 0, 100).items())
                    .extracting(ProductCard::id)
                    .contains(cable);
            assertThat(catalog.page("", "950", "featured", false, 0, 100).total())
                    .isEqualTo(catalog.page("", "18", "featured", false, 0, 100).total());
            assertThat(catalog.product(cable).categoryName()).isEqualTo("Màn hình");
            // "Sản phẩm liên quan" của một màn hình gồm cả sản phẩm thuộc danh mục gộp.
            assertThat(catalog.related(catalog.product(productId("Dell P2723D")), 50))
                    .extracting(ProductCard::id)
                    .contains(cable);
        } finally {
            db.update("UPDATE public.products SET category_key=NULL WHERE product_key=?", Long.valueOf(cable));
            db.update("DELETE FROM public.categories WHERE category_key=950");
            index.refresh();
        }
    }

    @Test
    void retiredCategoriesAndProductsWithoutOffersStayConsistent() throws Exception {
        // Danh mục ngừng dùng: sản phẩm của nó vào "Chưa phân loại", thẻ và bộ lọc khớp nhau.
        String monitor = productId("Dell P2723D");
        db.update("UPDATE public.categories SET category_status='inactive' WHERE category_key=18");
        try {
            index.refresh();
            assertThat(catalog.page("", "none", "featured", false, 0, 100).items())
                    .extracting(ProductCard::id)
                    .contains(monitor);
            assertThat(catalog.page("Dell P2723D", "", "featured", false, 0, 1)
                            .items()
                            .getFirst()
                            .categoryName())
                    .isEqualTo("Chưa phân loại");
        } finally {
            db.update("UPDATE public.categories SET category_status='UNKNOWN' WHERE category_key=18");
            index.refresh();
        }
        // Nhà bán duy nhất bị tắt: trang sản phẩm vẫn mở, ghi rõ chưa có nhà bán thay vì "Giá tại Chưa có chào bán".
        String cable = productId("Cáp sạc USB-C");
        db.update("UPDATE public.retailers SET is_active=false WHERE retailer_key=1");
        try {
            mvc.perform(get("/products/" + cable))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Chưa có nhà bán nào đang hiển thị")))
                    .andExpect(content().string(not(containsString("Giá tại Chưa có"))));
        } finally {
            db.update("UPDATE public.retailers SET is_active=true WHERE retailer_key=1");
        }
    }

    @Test
    void privatePagesRequireLogin() throws Exception {
        for (String path : new String[] {
            "/profile",
            "/profile/email",
            "/profile/phone",
            "/profile/password",
            "/profile/verify",
            "/profile/preferences",
            "/onboarding",
            "/favorites",
            "/cart",
            "/admin"
        }) mvc.perform(get(path)).andExpect(status().is3xxRedirection());
    }

    @Test
    void sampleChatMatchesWholeCategoryWords() {
        // "gram" (LG gram) không phải danh mục RAM; "màn hình" khớp danh mục Màn hình.
        assertThat(chat.reply("Tư vấn LG gram").productIds()).isEmpty();
        assertThat(chat.reply("Tư vấn màn hình văn phòng").productIds())
                .isNotEmpty()
                .allMatch(id -> catalog.product(id).categoryName().equals("Màn hình"));
    }

    @Test
    void missingPagesReturn404() throws Exception {
        mvc.perform(get("/no-such-page")).andExpect(status().isNotFound());
        mvc.perform(get("/products/not-found")).andExpect(status().isNotFound());
        mvc.perform(get("/products/999999")).andExpect(status().isNotFound());
        mvc.perform(get("/suppliers/not-found")).andExpect(status().isNotFound());
    }
}
