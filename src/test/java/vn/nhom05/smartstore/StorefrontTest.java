package vn.nhom05.smartstore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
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
import vn.nhom05.smartstore.chatbot.provider.ChatProvider;
import vn.nhom05.smartstore.chatbot.provider.NoAiChatProvider;
import vn.nhom05.smartstore.product.dto.CatalogFilter;
import vn.nhom05.smartstore.product.dto.Category;
import vn.nhom05.smartstore.product.dto.Offer;
import vn.nhom05.smartstore.product.dto.ProductCard;
import vn.nhom05.smartstore.product.dto.Spec;
import vn.nhom05.smartstore.product.dto.SpecSection;
import vn.nhom05.smartstore.product.dto.Warranty;
import vn.nhom05.smartstore.product.repository.CatalogRepository;
import vn.nhom05.smartstore.product.service.CatalogIndex;
import vn.nhom05.smartstore.product.service.CatalogService;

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
    ChatProvider chat;

    String productId(String query) {
        return catalog.page(query, "", "featured", 0, 1).items().getFirst().id();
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
                "/assistant",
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
        assertThat(catalog.page("Laptop Dell", "", "featured", 0, 24).items())
                .extracting(ProductCard::name)
                .containsExactlyInAnyOrder("Dell Latitude 7420 (16GB / 512GB)", "Dell Latitude 7420 (32GB / 1TB)");
        assertThat(catalog.page("dell laptop 32gb", "", "featured", 0, 24).total())
                .isEqualTo(1);
        assertThat(catalog.page("man hinh dell", "18", "featured", 0, 24).total())
                .isEqualTo(1);
        assertThat(catalog.page("cap sac", "", "featured", 0, 24).items())
                .extracting(ProductCard::name)
                .containsExactly("Cáp sạc USB-C 1m");
        mvc.perform(get("/products").param("q", "<script>alert(1)</script>"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("<script>alert(1)</script>"))));
    }

    @Test
    void categoriesUseVietnameseNamesAndIncludeUncategorizedProducts() {
        List<Category> categories = catalog.categories();
        assertThat(categories).extracting(Category::name).contains("Laptop", "Màn hình", "Chưa phân loại");
        assertThat(categories).extracting(Category::name).doesNotContain("Chuột", "Máy tính");
        assertThat(categories)
                .filteredOn(c -> c.id().equals("18"))
                .singleElement()
                .satisfies(c -> {
                    assertThat(c.name()).isEqualTo("Màn hình");
                    assertThat(c.parentId()).isNull();
                });
        assertThat(catalog.page("Dell P2723D", "", "featured", 0, 1)
                        .items()
                        .getFirst()
                        .categoryName())
                .isEqualTo("Màn hình");
        assertThat(catalog.page("", "none", "featured", 0, 24).items())
                .extracting(ProductCard::name)
                .containsExactlyInAnyOrder("Cáp sạc USB-C 1m", "Chuột Logitech M331 Silent Plus Đen");
        var computers = catalog.page("", "1", "featured", 0, 100).items();
        assertThat(computers).extracting(ProductCard::categoryId).containsOnly("2", "3");
        assertThat(catalog.page("", "999", "featured", 0, 24).total()).isZero();
    }

    @Test
    void pagingAndSortingRunOnTheIndex() {
        var first = catalog.page("", "", "price-asc", 0, 5);
        var second = catalog.page("", "", "price-asc", 1, 5);
        assertThat(first.total()).isEqualTo(24);
        assertThat(first.totalPages()).isEqualTo(5);
        assertThat(first.items()).hasSize(5);
        assertThat(second.items())
                .extracting(ProductCard::id)
                .doesNotContainAnyElementsOf(
                        first.items().stream().map(ProductCard::id).toList());
        var prices = catalog.page("", "", "price-asc", 0, 100).items().stream()
                .map(p -> p.bestOffer().price())
                .toList();
        assertThat(prices).isSortedAccordingTo(BigDecimal::compareTo);
        assertThat(catalog.page("", "", "featured", 9, 5).items()).isEmpty();
    }

    @Test
    void offersMapPipelineStockAndZeroPrices() {
        var product = catalog.product(productId("Dell Latitude 7420 16GB"));
        assertThat(product.offers()).hasSize(6);
        assertThat(product.bestOffer().available()).isTrue();
        assertThat(product.offers())
                .filteredOn(o -> o.availability().equals("UNKNOWN"))
                .allMatch(o -> !o.available());
        assertThat(product.offers()).extracting(Offer::price).doesNotContain(BigDecimal.ZERO);
        assertThat(product.offers())
                .noneMatch(o -> o.price() != null && o.price().signum() == 0);
        assertThat(catalog.page("Dell Latitude 7420 16GB", "", "featured", 0, 1)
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
            assertThat(catalog.page("lightning", "", "featured", 0, 5).items())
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
        var fpt = catalog.supplierOffers("5", 0, 30);
        assertThat(fpt.total()).isEqualTo(20);
        assertThat(fpt.items()).allMatch(row -> row.offer().supplierId().equals("5"));
        assertThat(fpt.items()).extracting(row -> row.productName()).doesNotContain("Cáp sạc USB-C 1m");
        assertThat(catalog.supplierOffers("1", 0, 30).items())
                .extracting(row -> row.productName())
                .contains("Cáp sạc USB-C 1m");
        assertThat(catalog.supplierOffers("5", 1, 10).items()).hasSize(10);
    }

    @Test
    void supplierPageMatchesTheSupplierFilterAndTheSupplierList() {
        for (var supplier : catalog.suppliers()) {
            var page = catalog.supplierOffers(supplier.id(), 0, 100);
            var filtered = catalog.page(
                    "",
                    null,
                    "featured",
                    0,
                    100,
                    new CatalogFilter(null, null, null, null, null, supplier.id(), null, null, null));
            assertThat(page.total()).isEqualTo(filtered.total()).isEqualTo(supplier.listingCount());
            assertThat(page.items())
                    .extracting(row -> row.offer().id())
                    .containsExactlyElementsOf(filtered.items().stream()
                            .map(card -> card.bestOffer().id())
                            .toList());
        }
    }

    @Test
    void sameModelAtDifferentRetailersIsComparedByProductGroup() throws Exception {
        var cellphones = catalog.product("201");
        assertThat(cellphones.offers()).extracting(Offer::supplierName).containsExactly("Phúc Anh", "CellphoneS");
        assertThat(cellphones.offers())
                .extracting(Offer::sourceUrl)
                .containsExactly(
                        "https://example.com/phucanh/asus-tuf-a16", "https://example.com/cellphones/asus-tuf-a16");
        assertThat(cellphones.bestOffer().supplierName()).isEqualTo("Phúc Anh");
        assertThat(cellphones.offers().getFirst().crawledLabel()).isEqualTo("20:30 · 01/11/2026");
        assertThat(catalog.page("TUF A16", "", "featured", 0, 10).items())
                .singleElement()
                .satisfies(card -> {
                    assertThat(card.retailerCount()).isEqualTo(2);
                    assertThat(card.bestOffer().price()).isEqualByComparingTo("35290000");
                });
        assertThat(catalog.featured(50))
                .filteredOn(card -> card.name().contains("FA607NUQ"))
                .hasSize(1);
        assertThat(catalog.comparison("2", 0, 100).items())
                .filteredOn(row -> row.product().name().contains("FA607NUQ"))
                .singleElement()
                .satisfies(row -> assertThat(row.offers())
                        .extracting(Offer::supplierName)
                        .containsExactly("Phúc Anh", "CellphoneS"));
        assertThat(catalog.related(cellphones, 20)).extracting(ProductCard::id).doesNotContain("201", "202");
        mvc.perform(get("/products/202"))
                .andExpect(content().string(containsString("Giá tại Phúc Anh")))
                .andExpect(content().string(containsString("Đang xem")))
                .andExpect(content()
                        .string(containsString("href=\"/products/201\" title=\"Xem sản phẩm này tại CellphoneS\"")))
                .andExpect(content().string(not(containsString("Rẻ hơn tại"))))
                .andExpect(content().string(containsString("Ghi nhận lúc")))
                .andExpect(content().string(containsString("22:30 · 01/11/2026")));
        assertThat(cellphones.ownOffer().supplierName()).isEqualTo("CellphoneS");
        mvc.perform(get("/products/201"))
                .andExpect(content().string(containsString("Giá tại CellphoneS")))
                .andExpect(content().string(containsString("35.990.000 ₫")))
                .andExpect(content().string(containsString("Rẻ hơn tại ")))
                .andExpect(content()
                        .string(containsString("href=\"/products/202\" title=\"Xem sản phẩm này tại Phúc Anh\"")));
    }

    @Test
    void detailQuickbarShowsGroupedSpecsAndWarrantyOfEachRetailer() throws Exception {
        db.update("INSERT INTO public.product_specifications (product_spec_key, product_key, spec_name, raw_value,"
                + " source) VALUES (99901, 201, 'warranty_information',"
                + " '- Bảo hành 12 tháng chính hãng<br>- 1 đổi 1 trong 15 ngày', 'sample')");
        try {
            var cellphones = catalog.product("201");
            assertThat(catalog.warranties(cellphones))
                    .extracting(Warranty::supplierName, Warranty::current, Warranty::lines)
                    .containsExactly(
                            tuple("CellphoneS", true, List.of("Bảo hành 12 tháng chính hãng", "1 đổi 1 trong 15 ngày")),
                            tuple("Phúc Anh", false, List.of()));
            assertThat(cellphones.specs())
                    .contains(new Spec("Bảo hành", "Bảo hành 12 tháng chính hãng, 1 đổi 1 trong 15 ngày"));
            assertThat(catalog.specSections(cellphones.specs()))
                    .extracting(SpecSection::name)
                    .containsExactly("Bộ xử lý (CPU)", "RAM", "Lưu trữ", "Kết nối và cổng", "Thông tin khác");
            mvc.perform(get("/products/201"))
                    .andExpect(content().string(containsString("href=\"#mo-ta\"")))
                    .andExpect(content().string(containsString("id=\"mo-ta\"")))
                    .andExpect(content().string(containsString("data-dialog-open=\"spec-dialog\"")))
                    .andExpect(content().string(containsString("data-dialog-open=\"warranty-dialog\"")))
                    .andExpect(content().string(containsString("<li>1 đổi 1 trong 15 ngày</li>")))
                    .andExpect(content().string(containsString("Nhà bán chưa ghi thông tin bảo hành")))
                    .andExpect(content().string(containsString("data-favorite=\"201\"")))
                    .andExpect(content().string(containsString("data-compare=\"201\"")));
        } finally {
            db.update("DELETE FROM public.product_specifications WHERE product_spec_key = 99901");
        }
        db.update("INSERT INTO public.product_specifications (product_spec_key, product_key, spec_name, raw_value,"
                + " source) VALUES (99902, 202, 'Bảo hành', '24 tháng', 'sample')");
        try {
            assertThat(catalog.warranties(catalog.product("201")))
                    .extracting(Warranty::lines)
                    .containsExactly(List.of(), List.of("Bảo hành 24 tháng"));
        } finally {
            db.update("DELETE FROM public.product_specifications WHERE product_spec_key = 99902");
        }
    }

    @Test
    void retailerDuplicatesShowAsOneProductWithOnePriceRowPerRetailer() throws Exception {
        assertThat(catalog.page("VY249HGR", "", "featured", 0, 10).items())
                .singleElement()
                .satisfies(card -> {
                    assertThat(card.retailerCount()).isEqualTo(2);
                    // Tin Phong Vũ rẻ hơn nhưng là máy trưng bày (URL "-demo--s"): giá tốt nhất là máy mới (QĐ2).
                    assertThat(card.bestOffer().price()).isEqualByComparingTo("2290000");
                    assertThat(card.bestOffer().displayUnit()).isFalse();
                    assertThat(card.imageUrl())
                            .isEqualTo("https://cdn2.cellphones.com.vn/358x/media/catalog/product/vy249hgr.png");
                });
        assertThat(catalog.product("211").offers())
                .extracting(Offer::productId, Offer::displayUnit)
                .containsExactly(tuple("212", true), tuple("211", false));
        assertThat(catalog.product("211").bestOffer().productId()).isEqualTo("211");
        var demo = catalog.product("214");
        assertThat(demo.offers()).extracting(Offer::productId).containsExactly("211", "214");
        assertThat(demo.ownOffer().productId()).isEqualTo("214");
        assertThat(demo.images())
                .containsExactly("https://cdn2.cellphones.com.vn/x/media/catalog/product/vy249hgr.png");
        assertThat(catalog.comparison("18", 0, 100).items())
                .filteredOn(row -> row.product().name().contains("VY249HGR"))
                .singleElement()
                .satisfies(row ->
                        assertThat(row.offers()).extracting(Offer::productId).containsExactly("212", "211"));
        assertThat(catalog.page("Logitech M331", "", "featured", 0, 10).items())
                .singleElement()
                .satisfies(card -> assertThat(card.bestOffer().price()).isEqualByComparingTo("289000"));
        // Không xét tồn kho: dòng Phong Vũ là tin trưng bày rẻ nhất có giá (212), không phải tin còn hàng (213).
        mvc.perform(get("/products/212"))
                .andExpect(content().string(containsString("Giá tại Phong Vũ")))
                .andExpect(content().string(not(containsString("/products/213\""))));
    }

    @Test
    void relatedProductsArePricedLikeTheViewedOne() {
        var monitor = catalog.product("211");
        List<ProductCard> related = catalog.related(monitor, 10);
        assertThat(related).extracting(ProductCard::id).doesNotContain("211", "212", "213", "214");
        assertThat(related).isNotEmpty();
        var prices = related.stream()
                .filter(card -> card.bestOffer().available())
                .map(card -> Math.abs(Math.log(card.bestOffer().price().doubleValue() / 2290000)))
                .toList();
        assertThat(prices).isSorted();
    }

    @Test
    void misGroupedProductsAreSplitByModelCode() {
        String dell = productId("Dell Latitude 7420 16GB");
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
        db.update("UPDATE public.product_listing_snapshots SET price=1650000 WHERE listing_observation_key IN (30015,"
                + " 30016)");
        try {
            index.refresh();
            List<String> names = catalog.page("", "", "price-asc", 0, 100).items().stream()
                    .map(ProductCard::name)
                    .toList();
            int mouse = indexOf(names, "M331");
            int monitor = indexOf(names, "VY249HGR");
            assertThat(mouse).isNotNegative().isLessThan(monitor);
            db.update("UPDATE public.product_listing_snapshots SET stock_status='LOW_STOCK', stock_quantity=NULL"
                    + " WHERE listing_observation_key IN (30015, 30016)");
            index.refresh();
            assertThat(catalog.page("M331", "", "featured", 0, 10).items())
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
        db.update("UPDATE public.product_specifications SET raw_value='32GB' WHERE product_spec_key=90006");
        try {
            index.refresh();
            assertThat(catalog.product("201").offers())
                    .extracting(Offer::supplierName)
                    .containsExactly("CellphoneS");
            assertThat(catalog.product("202").offers())
                    .extracting(Offer::supplierName)
                    .containsExactly("Phúc Anh");
            assertThat(catalog.page("FA607NUQ", "", "featured", 0, 10).items())
                    .hasSize(2)
                    .allSatisfy(card -> assertThat(card.retailerCount()).isEqualTo(1));
            assertThat(catalog.comparison("", 0, 100).items())
                    .noneMatch(row -> row.product().name().contains("FA607NUQ"));
        } finally {
            db.update("UPDATE public.product_specifications SET raw_value='16GB' WHERE product_spec_key=90006");
            index.refresh();
        }
        assertThat(catalog.product("201").offers()).hasSize(2);
    }

    @Test
    void catalogStillLoadsWhenAProductInASplitGroupLosesItsRetailer() {
        String dell = productId("Dell Latitude 7420 16GB");
        db.update("UPDATE public.products SET product_group_key=600 WHERE product_key=?", Long.valueOf(dell));
        db.update("UPDATE public.products SET product_name='Laptop Asus TUF Gaming A16 ZQ9988X (R7 170/ 16GB)'"
                + " WHERE product_key=202");
        db.update("UPDATE public.retailers SET is_active=false WHERE retailer_key=3");
        try {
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
        String id = productId("Cáp sạc USB-C");
        Offer before = catalog.product(id).offers().getFirst();
        db.update("UPDATE public.products SET is_active=false WHERE product_key=?", Long.valueOf(id));
        db.update("UPDATE public.product_listings SET is_active=false WHERE product_key=?", Long.valueOf(id));
        db.update(
                "UPDATE public.product_listing_snapshots SET is_current=false WHERE listing_key=?",
                Long.valueOf(before.id()));
        try {
            index.refresh();
            assertThat(catalog.page("cap sac", "", "featured", 0, 5).items())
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
        var cellphones = catalog.product("201");
        assertThat(cellphones.specs())
                .containsExactly(
                        new Spec("CPU", "AMD Ryzen 7 170 (8 lõi / 16 luồng)"),
                        new Spec("Dung lượng RAM", "16GB"),
                        new Spec("Cổng kết nối", "1 x USB-C, 2 x USB-A, 1 x HDMI 2.1"),
                        new Spec("Bluetooth", "Bluetooth 5.3"),
                        new Spec("Khe đọc thẻ nhớ", "Có"));
        assertThat(cellphones.specsFrom()).isNull();
        assertThat(cellphones.descriptionHtml())
                .contains("<li>Hiệu năng xử lý mạnh mẽ</li>")
                .doesNotContain("script");
        var phucAnh = catalog.product("202");
        assertThat(phucAnh.specs()).isEqualTo(cellphones.specs());
        assertThat(phucAnh.specsFrom()).isEqualTo("CellphoneS");
    }

    @Test
    void categoriesWithTheSameVietnameseNameAreMerged() {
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
                        .isEqualTo(catalog.page("", "18", "featured", 0, 100).total());
            });
            assertThat(catalog.page("", "18", "featured", 0, 100).items())
                    .extracting(ProductCard::id)
                    .contains(cable);
            assertThat(catalog.page("", "950", "featured", 0, 100).total())
                    .isEqualTo(catalog.page("", "18", "featured", 0, 100).total());
            assertThat(catalog.product(cable).categoryName()).isEqualTo("Màn hình");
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
        String monitor = productId("Dell P2723D");
        db.update("UPDATE public.categories SET category_status='inactive' WHERE category_key=18");
        try {
            index.refresh();
            assertThat(catalog.page("", "none", "featured", 0, 100).items())
                    .extracting(ProductCard::id)
                    .contains(monitor);
            assertThat(catalog.page("Dell P2723D", "", "featured", 0, 1)
                            .items()
                            .getFirst()
                            .categoryName())
                    .isEqualTo("Chưa phân loại");
        } finally {
            db.update("UPDATE public.categories SET category_status='UNKNOWN' WHERE category_key=18");
            index.refresh();
        }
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
    void accountFormsNeverSendCredentialsInTheUrl() throws Exception {
        for (String path : new String[] {"/login", "/register", "/forgot-password", "/verify"}) {
            String page = mvc.perform(get(path)).andReturn().getResponse().getContentAsString();
            String html = page.substring(page.indexOf("<main"), page.indexOf("</main>"));
            assertThat(html).contains("<form");
            assertThat(html.split("<form").length - 1)
                    .as(path)
                    .isEqualTo(html.split("<form method=\"post\"").length - 1);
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
        mvc.perform(get("/favorites?sort=name")).andExpect(redirectedUrl("/login?next=%2Ffavorites%3Fsort%3Dname"));
    }

    @Test
    void chatWithoutAiOnlySaysItIsNotConnected() {
        assertThat(chat).isInstanceOf(NoAiChatProvider.class);
        var reply = chat.reply(null, "Tư vấn màn hình văn phòng");
        assertThat(reply.content()).contains("chưa kết nối với AI");
        assertThat(reply.details()).as("không tự gợi ý sản phẩm").isNull();
        assertThat(chat.modelVersion()).isNull();
    }

    @Test
    void missingPagesReturn404() throws Exception {
        mvc.perform(get("/no-such-page")).andExpect(status().isNotFound());
        mvc.perform(get("/products/not-found")).andExpect(status().isNotFound());
        mvc.perform(get("/products/999999")).andExpect(status().isNotFound());
        mvc.perform(get("/suppliers/not-found")).andExpect(status().isNotFound());
    }
}
