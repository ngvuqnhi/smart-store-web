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
import vn.nhom05.smartstore.product.dto.Category;
import vn.nhom05.smartstore.product.dto.Offer;
import vn.nhom05.smartstore.product.dto.ProductCard;
import vn.nhom05.smartstore.product.dto.Spec;
import vn.nhom05.smartstore.product.service.CatalogIndex;
import vn.nhom05.smartstore.product.service.CatalogService;

/** Catalog đọc từ bản sao cấu trúc Supabase (db/dev/V5): khóa bigint, dữ liệu thô giống dữ liệu pipeline. */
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
        assertThat(catalog.page("man hinh", "18", "featured", false, 0, 24).total())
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
        assertThat(catalog.page("", "none", "featured", false, 0, 24).items())
                .extracting(ProductCard::name)
                .containsExactly("Cáp sạc USB-C 1m");
        // Lọc theo nhóm lớn (Máy tính = 1) gồm cả laptop (2) và máy để bàn (3).
        var computers = catalog.page("", "1", "featured", false, 0, 100).items();
        assertThat(computers).extracting(ProductCard::categoryId).containsOnly("2", "3");
        assertThat(catalog.page("", "999", "featured", false, 0, 24).total()).isZero();
    }

    @Test
    void pagingAndSortingRunOnTheIndex() {
        var first = catalog.page("", "", "price-asc", false, 0, 5);
        var second = catalog.page("", "", "price-asc", false, 1, 5);
        assertThat(first.total()).isEqualTo(20);
        assertThat(first.totalPages()).isEqualTo(4);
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
    void privatePagesRequireLogin() throws Exception {
        for (String path : new String[] {"/profile", "/cart", "/admin"})
            mvc.perform(get(path)).andExpect(status().is3xxRedirection());
    }

    @Test
    void missingPagesReturn404() throws Exception {
        mvc.perform(get("/products/not-found")).andExpect(status().isNotFound());
        mvc.perform(get("/products/999999")).andExpect(status().isNotFound());
        mvc.perform(get("/suppliers/not-found")).andExpect(status().isNotFound());
    }
}
