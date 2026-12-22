package vn.nhom05.smartstore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import vn.nhom05.smartstore.product.dto.Comparison;
import vn.nhom05.smartstore.product.service.CatalogService;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FavoritesAndCompareTest {
    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcTemplate db;

    @Autowired
    CatalogService catalog;

    record Login(String id, MockHttpSession session) {}

    MockHttpSession login(String email, String password) throws Exception {
        return (MockHttpSession) mvc.perform(post("/api/v1/auth/login")
                        .with(csrf())
                        .param("email", email)
                        .param("password", password))
                .andExpect(status().isOk())
                .andReturn()
                .getRequest()
                .getSession(false);
    }

    Login customer() throws Exception {
        String email = UUID.randomUUID() + "@example.test";
        String phone = String.format("09%08d", ThreadLocalRandom.current().nextInt(100_000_000));
        var created = mvc.perform(post("/api/v1/auth/register")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "email", email, "phone", phone, "password", "StrongPass123!", "fullName", "Test"))))
                .andExpect(status().isCreated())
                .andReturn();
        db.update("UPDATE app.users SET email_verified_at=now() WHERE email=?", email);
        String id = json.readTree(created.getResponse().getContentAsString())
                .get("id")
                .asText();
        return new Login(id, login(email, "StrongPass123!"));
    }

    String productId(String query) {
        return catalog.page(query, "", "featured", 0, 1).items().getFirst().id();
    }

    @Test
    void favoritesBelongToTheCustomerAndSavingTwiceKeepsOneRow() throws Exception {
        Login a = customer();
        String laptop = productId("Dell Latitude 7420 16GB");
        mvc.perform(put("/api/v1/favorites/" + laptop).session(a.session()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.favorite").value(true))
                .andExpect(jsonPath("$.count").value(1));
        mvc.perform(put("/api/v1/favorites/" + laptop).session(a.session()).with(csrf()))
                .andExpect(jsonPath("$.count").value(1));
        mvc.perform(get("/api/v1/favorites/ids").session(a.session()))
                .andExpect(jsonPath("$[0]").value(laptop));
        mvc.perform(get("/api/v1/favorites").session(a.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].productId").value(laptop))
                .andExpect(jsonPath("$[0].name").value(containsString("Dell Latitude 7420")))
                .andExpect(jsonPath("$[0].addedAt").isString())
                .andExpect(jsonPath("$[0].product.bestOffer.price").exists());

        Login b = customer();
        mvc.perform(get("/api/v1/favorites").session(b.session()))
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(put("/api/v1/favorites/999999999999").session(a.session()).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/v1/favorites/abc").session(a.session()).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/v1/favorites/" + laptop).session(a.session())).andExpect(status().isForbidden());

        mvc.perform(delete("/api/v1/favorites/" + laptop).session(a.session()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.favorite").value(false))
                .andExpect(jsonPath("$.count").value(0));
    }

    @Test
    void onlyCustomersHaveFavorites() throws Exception {
        mvc.perform(get("/api/v1/favorites")).andExpect(status().isUnauthorized());
        mvc.perform(get("/favorites")).andExpect(redirectedUrl("/login?next=%2Ffavorites"));
        MockHttpSession admin = login("admin@example.test", "DemoAdmin123!");
        mvc.perform(get("/api/v1/favorites").session(admin)).andExpect(status().isForbidden());
        mvc.perform(get("/favorites").session(admin)).andExpect(status().isForbidden());
        mvc.perform(get("/favorites").session(customer().session()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"favorites-grid\"")));
    }

    @Test
    void favoriteThatLeftTheCatalogIsKeptAndCanBeRemoved() throws Exception {
        Login a = customer();
        db.update("INSERT INTO app.favorites(user_id,product_key) VALUES (?::uuid,'999999999')", a.id());
        mvc.perform(get("/api/v1/favorites").session(a.session()))
                .andExpect(jsonPath("$[0].productId").value("999999999"))
                .andExpect(jsonPath("$[0].product").doesNotExist())
                .andExpect(jsonPath("$[0].name").value("Sản phẩm không còn trên catalog"));
        mvc.perform(delete("/api/v1/favorites/999999999").session(a.session()).with(csrf()))
                .andExpect(jsonPath("$.count").value(0));
    }

    @Test
    void favoritesPageReusesProductCardsAndSortsOnTheServer() throws Exception {
        Login a = customer();
        String laptop = productId("Dell Latitude 7420 16GB");
        String monitor = productId("Dell P2723D");
        for (String id : java.util.List.of(laptop, monitor))
            mvc.perform(put("/api/v1/favorites/" + id).session(a.session()).with(csrf()))
                    .andExpect(status().isOk());
        db.update("INSERT INTO app.favorites(user_id,product_key) VALUES (?::uuid,'999999999')", a.id());
        var cards = catalog.cardsOf(java.util.List.of(laptop, monitor));
        boolean laptopCheaper = cards.get(laptop)
                        .bestOffer()
                        .price()
                        .compareTo(cards.get(monitor).bestOffer().price())
                < 0;
        String cheap = laptopCheaper ? laptop : monitor;
        String dear = laptopCheaper ? monitor : laptop;

        String html = mvc.perform(get("/favorites").param("sort", "price-asc").session(a.session()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("class=\"page-heading\"")))
                .andExpect(content().string(containsString("<option value=\"price-asc\" selected=\"selected\">")))
                .andExpect(content().string(containsString("class=\"product-card is-unavailable\"")))
                .andExpect(content().string(containsString("Sản phẩm không còn trên catalog")))
                .andExpect(content().string(containsString("data-compare=\"" + laptop + "\"")))
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(html.indexOf("data-favorite=\"" + cheap + "\""))
                .isPositive()
                .isLessThan(html.indexOf("data-favorite=\"" + dear + "\""));
        assertThat(html.indexOf("data-favorite=\"" + dear + "\""))
                .isLessThan(html.indexOf("data-favorite=\"999999999\""));
        assertThat(html.indexOf("id=\"favorites-empty\" hidden")).isPositive();

        String recent = mvc.perform(get("/favorites").session(a.session()))
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(recent.indexOf("data-favorite=\"999999999\""))
                .isLessThan(recent.indexOf("data-favorite=\"" + laptop + "\""));
    }

    @Test
    void sameModelFromAnotherRetailerIsOneFavoriteAndOneCompareColumn() throws Exception {
        // 201 (CellphoneS) và 202 (Phúc Anh) là cùng một Asus TUF FA607NUQ đã gộp so giá.
        assertThat(catalog.sameModelIds("201")).containsExactlyInAnyOrder("201", "202");
        Login a = customer();
        mvc.perform(put("/api/v1/favorites/201").session(a.session()).with(csrf()))
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.sameModel.length()").value(2));
        mvc.perform(get("/api/v1/favorites/state").session(a.session()))
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.ids.length()").value(2));
        mvc.perform(put("/api/v1/favorites/202").session(a.session()).with(csrf()))
                .andExpect(jsonPath("$.favorite").value(true))
                .andExpect(jsonPath("$.count").value(1));
        mvc.perform(get("/api/v1/favorites").session(a.session()))
                .andExpect(jsonPath("$.length()").value(1));
        mvc.perform(delete("/api/v1/favorites/202").session(a.session()).with(csrf()))
                .andExpect(jsonPath("$.favorite").value(false))
                .andExpect(jsonPath("$.count").value(0));

        Comparison comparison = catalog.compare(java.util.List.of("201", "202"));
        assertThat(comparison.products()).singleElement().satisfies(c -> assertThat(c.id())
                .isEqualTo("201"));
        assertThat(comparison.products().getFirst().retailerCount()).isEqualTo(2);
    }

    @Test
    void favoritesAreCappedAt500() throws Exception {
        Login a = customer();
        db.update(
                "INSERT INTO app.favorites(user_id,product_key) SELECT ?::uuid, 'x' || g FROM generate_series(1,500) g",
                a.id());
        mvc.perform(put("/api/v1/favorites/" + productId("Dell Latitude 7420 16GB"))
                        .session(a.session())
                        .with(csrf()))
                .andExpect(status().isConflict());
    }

    @Test
    void compareLinesUpConfigurationsAndMarksDifferences() {
        String small = productId("Dell Latitude 7420 16GB");
        String large = productId("Dell Latitude 7420 32GB");
        Comparison comparison = catalog.compare(java.util.List.of(small, large, small, "999999999"));
        assertThat(comparison.products()).extracting(Comparison.Column::id).containsExactly(small, large);
        assertThat(comparison.missing()).containsExactly("999999999");
        assertThat(comparison.truncated()).isFalse();
        assertThat(comparison.mixedCategories()).isFalse();
        Comparison.Row ram = comparison.rows().stream()
                .filter(r -> r.name().equals("RAM") && r.group().equals("Cấu hình chính"))
                .findFirst()
                .orElseThrow();
        assertThat(ram.values()).containsExactly("16 GB", "32 GB");
        assertThat(ram.differs()).isTrue();
        assertThat(comparison.rows()).allMatch(r -> r.values().size() == 2);
        assertThat(comparison.rows().getFirst().group()).isEqualTo("Cấu hình chính");
        assertThat(comparison.rows())
                .filteredOn(r -> r.name().equals("Dung lượng RAM"))
                .extracting(Comparison.Row::group)
                .containsExactly("RAM");
        assertThat(comparison.rows())
                .filteredOn(r -> r.name().equals("Hệ điều hành"))
                .extracting(Comparison.Row::group)
                .containsExactly("Hệ điều hành");
        assertThat(comparison.products())
                .extracting(Comparison.Column::topCategoryId)
                .doesNotContainNull();
    }

    @Test
    void compareGroupsByTopCategoryNotByExactType() throws Exception {
        String laptop = productId("Dell Latitude 7420 16GB");
        String desktop = catalog.page("", categoryId("Máy tính để bàn"), "featured", 0, 1)
                .items()
                .getFirst()
                .id();
        String monitor = productId("Dell P2723D");
        Comparison sameGroup = catalog.compare(java.util.List.of(laptop, desktop));
        assertThat(sameGroup.products())
                .extracting(Comparison.Column::topCategoryName)
                .containsOnly("Máy tính");
        assertThat(sameGroup.mixedCategories()).isFalse();
        assertThat(catalog.compare(java.util.List.of(laptop, monitor)).mixedCategories())
                .isTrue();
        mvc.perform(get("/api/v1/products")
                        .param("q", "Dell Latitude 7420 16GB")
                        .param("size", "1"))
                .andExpect(jsonPath("$.items[0].topCategoryName").value("Máy tính"));
    }

    String categoryId(String name) {
        return catalog.categories().stream()
                .filter(c -> c.name().equals(name))
                .findFirst()
                .orElseThrow()
                .id();
    }

    @Test
    void comparePageShowsUpToThreeProductsAndExplainsWhatWasLeftOut() throws Exception {
        String small = productId("Dell Latitude 7420 16GB");
        String large = productId("Dell Latitude 7420 32GB");
        mvc.perform(get("/compare").param("ids", small + "," + large))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-compare-column=\"" + small + "\"")))
                .andExpect(content().string(containsString("data-compare-column=\"" + large + "\"")))
                .andExpect(content().string(containsString("Cấu hình chính")))
                .andExpect(content().string(containsString("is-different")))
                .andExpect(content()
                        .string(containsString(
                                "<title>So sánh Dell Latitude 7420 (16GB / 512GB) vs Dell Latitude 7420 (32GB / 1TB)")))
                .andExpect(content().string(containsString("data-compare-open")))
                .andExpect(content().string(containsString("Chỉ xem điểm khác biệt")))
                .andExpect(content().string(not(containsString("tối đa 3 sản phẩm cùng lúc"))));
        mvc.perform(get("/compare"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Chưa có sản phẩm để so sánh")));
        var ids = catalog.page("", "", "featured", 0, 4).items().stream()
                .map(p -> p.id())
                .toList();
        mvc.perform(get("/compare").param("ids", String.join(",", ids)))
                .andExpect(content().string(containsString("tối đa 3 sản phẩm cùng lúc")));
        mvc.perform(get("/compare").param("ids", small + ",999999999"))
                .andExpect(content().string(containsString("không còn trên catalog")));
    }
}
