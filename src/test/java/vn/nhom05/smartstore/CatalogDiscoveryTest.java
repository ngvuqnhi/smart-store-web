package vn.nhom05.smartstore;

import static org.assertj.core.api.Assertions.assertThat;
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
        var cards = catalog.page("Dell Latitude 7420", "", "price-asc", false, 0, 24)
                .items();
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
        mvc.perform(get("/api/v1/products/filters").param("q", "Dell"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ram[0]").value(16))
                .andExpect(jsonPath("$.ram[1]").value(32));
        mvc.perform(get("/products").param("q", "Dell").param("ram", "16").param("storage", "512"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"ram\"")))
                .andExpect(content().string(containsString("value=\"16\" selected=\"selected\"")));
    }

    @Test
    void supplierFilterUsesThatSuppliersPriceAndAvailability() {
        var product = catalog.product(catalog.page("Dell 16GB", "", "featured", false, 0, 1)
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
        var result = catalog.page("Dell", "", "price-asc", true, 0, 24, exact);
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
        assertThat(catalog.page("Dell", "", "price-asc", true, 0, 24, cheaper).items())
                .isEmpty();
        var out = product.offers().stream()
                .filter(o -> o.availability().equals("OUT_OF_STOCK"))
                .findFirst()
                .orElseThrow();
        var outFilter = new CatalogFilter("dell", 16, 512, null, null, out.supplierId(), null, null);
        assertThat(catalog.page("Dell", "", "price-asc", true, 0, 24, outFilter).items())
                .isEmpty();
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
                false,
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
}
