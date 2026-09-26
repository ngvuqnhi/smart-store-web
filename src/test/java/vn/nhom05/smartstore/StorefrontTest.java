package vn.nhom05.smartstore;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import vn.nhom05.smartstore.product.service.DemoCatalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class StorefrontTest {
    @Autowired MockMvc mvc;
    @Autowired DemoCatalog catalog;

    @ParameterizedTest
    @ValueSource(strings = {"/", "/products", "/categories", "/products/dell-latitude-7420", "/products/hp-laserjet",
        "/suppliers", "/suppliers/tech", "/suppliers/computer", "/suppliers/compare", "/suppliers/compare?category=laptop",
        "/cart", "/recommendations", "/recommendations?submitted=true", "/recommendations/results",
        "/recommendations/results?category=laptop&budget=20000000", "/login", "/register", "/profile", "/admin"})
    void rendersCompletePagesWithoutDatabase(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith("text/html"))
            .andExpect(content().string(containsString("id=\"main-content\"")))
            .andExpect(content().string(containsString("/css/main.css")))
            .andExpect(content().string(containsString("id=\"chatbot-panel\"")))
            .andExpect(content().string(not(containsString("th:replace"))));
    }

    @Test void searchSupportsWordOrderAndFilters() throws Exception {
        mvc.perform(get("/products").param("q", "Laptop Dell")).andExpect(status().isOk())
            .andExpect(content().string(containsString("Dell Latitude 7420")))
            .andExpect(content().string(not(containsString("ThinkPad"))));
        assertThat(catalog.search("", "laptop", "price-asc", true)).hasSize(5)
            .isSortedAccordingTo(java.util.Comparator.comparingLong(p -> p.bestOffer().price()));
        assertThat(catalog.search("man hinh", "monitor", "featured", false)).hasSize(1);
        assertThat(catalog.search("", "printer", "featured", true)).isEmpty();
    }

    @Test void handlesEmptyResultsAndEscapesUserInput() throws Exception {
        mvc.perform(get("/products").param("q", "<script>alert(1)</script>"))
            .andExpect(status().isOk()).andExpect(content().string(containsString("Chưa tìm thấy sản phẩm")))
            .andExpect(content().string(not(containsString("<script>alert(1)</script>"))));
        mvc.perform(get("/recommendations").param("submitted", "true").param("budget", "0"))
            .andExpect(status().isOk()).andExpect(content().string(containsString("Chưa có lựa chọn trong ngân sách")));
    }

    @Test void selectsAvailableOfferInsteadOfCheaperOutOfStockOffer() {
        var product = catalog.find("dell-latitude-7420").orElseThrow();
        assertThat(product.bestOffer().supplierId()).isEqualTo("tech");
        assertThat(product.bestOffer().stock()).isPositive();
        assertThat(product.offers().getLast().price()).isLessThan(product.bestOffer().price());
    }

    @Test void missingRecordsReturn404() throws Exception {
        mvc.perform(get("/products/does-not-exist")).andExpect(status().isNotFound());
        mvc.perform(get("/suppliers/does-not-exist")).andExpect(status().isNotFound());
    }


    @Test void compareTableShowsEverySupplierAndMarksCheapestAvailableOffer() throws Exception {
        mvc.perform(get("/suppliers/compare")).andExpect(status().isOk())
            .andExpect(content().string(containsString("Supplier Tech")))
            .andExpect(content().string(containsString("Supplier Office")))
            .andExpect(content().string(containsString("Supplier Computer")))
            .andExpect(content().string(containsString("class=\"best\"")));
        mvc.perform(get("/suppliers/compare").param("category", "printer")).andExpect(status().isOk())
            .andExpect(content().string(containsString("HP LaserJet Pro M404dn")))
            .andExpect(content().string(not(containsString("Dell Latitude 7420"))));
    }

    @Test void resultsPageKeepsBudgetAndDropsPricierProducts() throws Exception {
        mvc.perform(get("/recommendations/results").param("budget", "2000000")).andExpect(status().isOk())
            .andExpect(content().string(containsString("Samsung 980 SSD NVMe 1TB")))
            .andExpect(content().string(not(containsString("Dell Latitude 7420"))));
        mvc.perform(get("/recommendations/results").param("budget", "1")).andExpect(status().isOk())
            .andExpect(content().string(containsString("Chưa có lựa chọn trong ngân sách")));
        mvc.perform(get("/recommendations/results").param("budget", "99999999999")).andExpect(status().isOk())
            .andExpect(content().string(containsString("1.000.000.000")));
    }

    @Test void offerForReturnsOnePricePerSupplier() {
        var product = catalog.find("thinkpad-t14").orElseThrow();
        assertThat(product.offerFor("office")).isPresent().get()
            .extracting(DemoCatalog.Offer::supplierName).isEqualTo("Supplier Office");
        assertThat(product.offerFor("khong-ton-tai")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/products", "/cart", "/profile"})
    void everyPageLinksAccountAndComparePages(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isOk())
            .andExpect(content().string(containsString("/suppliers/compare")))
            .andExpect(content().string(containsString("/register")))
            .andExpect(content().string(containsString("/profile")));
    }
    @ParameterizedTest
    @ValueSource(strings = {"/css/main.css", "/js/main.js", "/js/cart.js", "/js/tracking.js", "/js/chatbot.js",
        "/js/recommendation.js", "/images/icons.svg", "/images/favicon.svg"})
    void servesLocalAssets(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isOk());
    }
}
