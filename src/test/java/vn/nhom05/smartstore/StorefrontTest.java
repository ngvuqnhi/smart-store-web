package vn.nhom05.smartstore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import vn.nhom05.smartstore.product.service.CatalogService;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StorefrontTest {
    @Autowired
    MockMvc mvc;

    @Autowired
    CatalogService catalog;

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/",
                "/products",
                "/categories",
                "/products/dell-latitude-7420",
                "/products/hp-laserjet",
                "/suppliers",
                "/suppliers/fptshop",
                "/suppliers/compare",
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
        var phrases = java.util.List.of(
                "dữ liệu mẫu",
                "minh họa",
                "giả lập",
                "chưa nối",
                "chưa kết nối",
                "example.com",
                "trợ lý mẫu",
                "bản trải nghiệm",
                "demo");
        var offenders = new java.util.ArrayList<String>();
        for (String root : new String[] {"src/main/resources/templates", "src/main/resources/static/js"}) {
            try (var files = java.nio.file.Files.walk(java.nio.file.Path.of(root))) {
                for (var file : files.filter(java.nio.file.Files::isRegularFile).toList()) {
                    String text = java.nio.file.Files.readString(file).toLowerCase(java.util.Locale.ROOT);
                    for (String phrase : phrases) if (text.contains(phrase)) offenders.add(file + ": " + phrase);
                }
            }
        }
        assertThat(offenders).isEmpty();
    }

    @Test
    void searchHandlesAccentsAndWordOrder() throws Exception {
        assertThat(catalog.search("Laptop Dell", "", "featured", false)).hasSize(1);
        assertThat(catalog.search("man hinh", "monitor", "featured", false)).hasSize(1);
        assertThat(catalog.search("", "printer", "featured", true)).isEmpty();
        mvc.perform(get("/products").param("q", "<script>alert(1)</script>"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("<script>alert(1)</script>"))));
    }

    @Test
    void privatePagesRequireLogin() throws Exception {
        for (String path : new String[] {"/profile", "/cart", "/admin"})
            mvc.perform(get(path)).andExpect(status().is3xxRedirection());
    }

    @Test
    void catalogHasVariantsAndNoUnknownStockAsAvailable() {
        var p = catalog.find("dell-latitude-7420").orElseThrow();
        assertThat(p.variants()).hasSize(2);
        assertThat(p.offers()).hasSize(6);
        assertThat(p.bestOffer().available()).isTrue();
        assertThat(p.offers().stream()
                        .filter(o -> o.availability().equals("UNKNOWN"))
                        .allMatch(o -> !o.available() && o.price() == null))
                .isTrue();
        var second = catalog.find(p.id(), p.variants().get(1).id()).orElseThrow();
        assertThat(second.offers()).allMatch(o -> o.variantId().equals(second.selectedVariantId()));
    }

    @Test
    void missingPagesReturn404() throws Exception {
        mvc.perform(get("/products/not-found")).andExpect(status().isNotFound());
        mvc.perform(get("/suppliers/not-found")).andExpect(status().isNotFound());
    }
}
