package vn.nhom05.smartstore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import vn.nhom05.smartstore.product.dto.CatalogFilter;
import vn.nhom05.smartstore.product.dto.Offer;
import vn.nhom05.smartstore.product.dto.ProductVariant;
import vn.nhom05.smartstore.product.service.CatalogService;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CatalogDiscoveryTest {
    @Autowired
    CatalogService catalog;

    @Autowired
    MockMvc mvc;

    @Test
    void variantsHaveSeparateCardsLinksPricesAndOffers() throws Exception {
        var cards = catalog.page("Dell Latitude 7420", "", "price-asc", 0, 24).items();
        assertThat(cards).hasSize(2);
        assertThat(cards).allSatisfy(c -> assertThat(c.variantCount()).isEqualTo(2));
        var first = catalog.product(cards.getFirst().id());
        assertThat(first.variants()).hasSize(2);
        assertThat(first.variants().stream().filter(ProductVariant::selected)).hasSize(1);
        for (var variant : first.variants()) {
            var target = catalog.product(variant.productId());
            assertThat(target.variants().stream()
                            .filter(ProductVariant::selected)
                            .findFirst()
                            .orElseThrow()
                            .label())
                    .isEqualTo(variant.label());
            assertThat(target.offers())
                    .allSatisfy(o -> assertThat(o.productId()).isEqualTo(variant.productId()));
            assertThat(variant.bestOffer().price())
                    .isEqualByComparingTo(target.bestOffer().price());
        }
        mvc.perform(get("/products/" + first.id()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"configurations\"")))
                .andExpect(content().string(containsString("aria-current=\"true\"")))
                .andExpect(content().string(containsString("Dữ liệu cũ")));
    }

    @Test
    void filtersAreAppliedTogetherAndUnknownConfigurationDoesNotMatch() throws Exception {
        mvc.perform(get("/api/v1/products")
                        .param("q", "Dell")
                        .param("brand", "dell")
                        .param("ram", "16")
                        .param("storage", "512")
                        .param("minPrice", "0")
                        .param("maxPrice", "30000000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].configuration").value("RAM 16 GB · Lưu trữ 512 GB"));
        mvc.perform(get("/api/v1/products")
                        .param("q", "Dell")
                        .param("ram", "16")
                        .param("storage", "1024"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/v1/products/filters").param("q", "Dell").param("category", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profile").value("Laptop"))
                .andExpect(jsonPath("$.facets[?(@.key == 'ram')].options[*].value", contains("16", "32")));
        String html = mvc.perform(
                        get("/products").param("q", "Dell").param("ram", "16").param("storage", "512"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(html)
                .contains("name=\"ram\"")
                .containsPattern("value=\"16\"\\s+data-auto-submit\\s+checked=\"checked\"");
    }

    @Test
    void optionCountsMatchTheResultsAfterPickingThemWithOtherFiltersOn() {
        for (var supplier : catalog.suppliers()) {
            CatalogFilter bySupplier = new CatalogFilter(null, null, null, null, null, supplier.id(), null, null);
            for (var facet : catalog.facets("", "2", bySupplier).facets()) {
                if (!facet.key().equals("ram") && !facet.key().equals("brand")) continue;
                for (var option : facet.options()) {
                    CatalogFilter picked = facet.key().equals("ram")
                            ? new CatalogFilter(
                                    null, Integer.valueOf(option.value()), null, null, null, supplier.id(), null, null)
                            : new CatalogFilter(option.value(), null, null, null, null, supplier.id(), null, null);
                    assertThat(catalog.page("", "2", "featured", 0, 100, picked).total())
                            .as("%s=%s ở %s", facet.key(), option.value(), supplier.name())
                            .isEqualTo(option.count());
                }
            }
        }
        // Giá chọn cùng nhà bán: đếm theo giá chào bán của nhà bán đó như danh sách.
        var supplier = catalog.suppliers().getFirst();
        CatalogFilter cheap =
                new CatalogFilter(null, null, null, null, null, supplier.id(), null, new BigDecimal("30000000"));
        long total = catalog.page("", "2", "featured", 0, 100, cheap).total();
        assertThat(catalog.facets("", "2", cheap).facets())
                .filteredOn(f -> f.key().equals("ram"))
                .allSatisfy(f -> assertThat(
                                f.options().stream().mapToLong(o -> o.count()).sum())
                        .isGreaterThanOrEqualTo(total > 0 ? 1 : 0));
    }

    @Test
    void eachCategoryGetsItsOwnFilters() throws Exception {
        mvc.perform(get("/api/v1/products/filters").param("category", "18"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profile").value("Màn hình"))
                .andExpect(jsonPath("$.facets[?(@.key == 'refresh')].label").value(contains("Tần số quét")))
                .andExpect(jsonPath("$.facets[?(@.key == 'ram')]").isEmpty())
                .andExpect(jsonPath("$.pricePresets[0].label").value("Dưới 3 triệu"));
        mvc.perform(get("/api/v1/products").param("category", "18").param("refresh", "120"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].name").value(containsString("VY249HGR")));
        mvc.perform(get("/api/v1/products").param("category", "18").param("refresh", "75"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/v1/products").param("refresh", "<script>")).andExpect(status().isBadRequest());
        mvc.perform(get("/products").param("category", "18"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-facet=\"refresh\"")))
                .andExpect(content().string(containsString("data-price-range=\"0-3000000\"")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("name=\"ram\""))));
    }

    @Test
    void searchToleratesTyposAndUnitSpacing() throws Exception {
        long exact = catalog.page("Dell Latitude", "", "featured", 0, 24).total();
        assertThat(exact).isPositive();
        assertThat(catalog.page("Dell Latitdue", "", "featured", 0, 24).total()).isEqualTo(exact);
        assertThat(catalog.correctedQuery("Dell Latitdue")).isEqualTo("Dell latitude");
        assertThat(catalog.correctedQuery("Dell Latitude")).isNull();
        assertThat(catalog.page("Kingston 32 GB", "", "featured", 0, 24).items())
                .anySatisfy(c -> assertThat(c.name()).contains("Kingston Fury Beast 32GB"));
        assertThat(catalog.page("Kingston 64 GB", "", "featured", 0, 24).total())
                .isZero();
        mvc.perform(get("/products").param("q", "Dell Latitdue"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-corrected-query")))
                .andExpect(content().string(containsString("Dell latitude")));
        mvc.perform(get("/products").param("q", "Dell Latitude"))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("data-corrected-query"))));
    }

    @Test
    void supplierFilterUsesThatSuppliersPriceAndAvailability() {
        var product = catalog.product(catalog.page("Dell 16GB", "", "featured", 0, 1)
                .items()
                .getFirst()
                .id());
        var expensive = product.offers().stream()
                .filter(Offer::available)
                .max(Offer.CHEAPEST)
                .orElseThrow();
        assertThat(expensive.price()).isGreaterThan(product.bestOffer().price());
        var exact = new CatalogFilter(
                "dell", 16, 512, null, null, expensive.supplierId(), expensive.price(), expensive.price());
        var result = catalog.page("Dell", "", "price-asc", 0, 24, exact);
        assertThat(result.items()).hasSize(1);
        assertThat(result.items().getFirst().bestOffer().id()).isEqualTo(expensive.id());
        var cheaper = new CatalogFilter(
                "dell",
                16,
                512,
                null,
                null,
                expensive.supplierId(),
                null,
                product.bestOffer().price());
        assertThat(catalog.page("Dell", "", "price-asc", 0, 24, cheaper).items())
                .isEmpty();
        var out = product.offers().stream()
                .filter(o -> o.availability().equals("OUT_OF_STOCK"))
                .findFirst()
                .orElseThrow();
        // Hết hàng theo dữ liệu gốc vẫn hiện giá: web không dùng tồn kho.
        var outFilter = new CatalogFilter("dell", 16, 512, null, null, out.supplierId(), null, null);
        assertThat(catalog.page("Dell", "", "price-asc", 0, 24, outFilter).items())
                .extracting(c -> c.bestOffer().id())
                .contains(out.id());
    }

    @Test
    void invalidFiltersReturnBadRequest() throws Exception {
        for (String query : List.of(
                "ram=-1",
                "ram=unknown",
                "storage=0",
                "minPrice=-1",
                "maxPrice=1.5",
                "minPrice=200&maxPrice=100",
                "supplier=999999",
                "minPrice=1000000000001"))
            mvc.perform(get("/api/v1/products?" + query)).andExpect(status().isBadRequest());
    }

    @Test
    void paginationRetainsFiltersAndZeroBudgetDoesNotMeanUnlimited() throws Exception {
        var filtered = catalog.page(
                "",
                "",
                "price-asc",
                0,
                1,
                new CatalogFilter(null, null, null, null, null, null, BigDecimal.ZERO, BigDecimal.ZERO));
        assertThat(filtered.items()).isEmpty();
        for (int page = 0; page < 2; page++)
            mvc.perform(get("/api/v1/products")
                            .param("q", "Dell Latitude")
                            .param("brand", "dell")
                            .param("minPrice", "1")
                            .param("maxPrice", "1000000000")
                            .param("size", "1")
                            .param("page", Integer.toString(page))
                            .param("sort", "price-asc"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.total").value(2))
                    .andExpect(jsonPath("$.items.length()").value(1))
                    .andExpect(jsonPath("$.items[0].configuration")
                            .value(page == 0 ? "RAM 16 GB · Lưu trữ 512 GB" : "RAM 32 GB · Lưu trữ 1 TB"));
    }

    @Test
    void aReloadedRetailerLinkShowsOnlyItsNewestListingAndOldKeysMoveToIt() throws Exception {
        // Dữ liệu mẫu V10_1: cùng link FPT Shop có tin cũ 2021 (sản phẩm 221) và tin mới 2022 (sản phẩm 222, nhóm
        // khác); sản phẩm 223 không còn tin đăng nào.
        var cards = catalog.page("HP 14-hc0028TU", "", "featured", 0, 24).items();
        assertThat(cards).extracting(c -> c.id()).containsExactly("222");
        assertThat(cards.getFirst().retailerCount()).isEqualTo(1);
        assertThat(cards.getFirst().bestOffer().id()).isEqualTo("2022");
        assertThat(cards.getFirst().bestOffer().price()).isEqualByComparingTo("15990000");

        var product = catalog.product("222");
        assertThat(product.offers()).extracting(Offer::id).containsExactly("2022");
        assertThat(catalog.history("2022"))
                .extracting(p -> p.price().toBigInteger().intValue())
                .containsExactly(15490000, 15990000);

        for (String old : List.of("221", "223")) {
            assertThat(catalog.product(old).id()).isEqualTo("222");
            mvc.perform(get("/products/" + old)).andExpect(redirectedUrl("/products/222"));
        }
        assertThat(catalog.canonicalProductId("221")).isEqualTo("222");
        assertThat(catalog.cardsOf(List.of("221")).get("221").id()).isEqualTo("222");
        mvc.perform(get("/products/222")).andExpect(status().isOk());
    }

    @Test
    void invalidFiltersAreRejectedWithBadRequestOnTheApiAndThePage() throws Exception {
        String[][] cases = {
            {"ram", "abc"},
            {"ram", "0"},
            {"storage", "-1"},
            {"minPrice", "-5"},
            {"maxPrice", "1.5"},
            {"brand", "x".repeat(101)}
        };
        for (String[] bad : cases) {
            mvc.perform(get("/api/v1/products").param(bad[0], bad[1]))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").isNotEmpty());
            mvc.perform(get("/products").param(bad[0], bad[1])).andExpect(status().isBadRequest());
        }
        mvc.perform(get("/api/v1/products").param("minPrice", "20").param("maxPrice", "10"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Giá tối thiểu không được lớn hơn giá tối đa."));
        mvc.perform(get("/api/v1/products").param("ram", "").param("brand", "")).andExpect(status().isOk());
    }
}
