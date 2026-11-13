package vn.nhom05.smartstore;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import vn.nhom05.smartstore.product.service.CatalogService;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BackendIntegrationTest {
    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcTemplate db;

    @Autowired
    CatalogService catalog;

    record Login(String email, String id, MockHttpSession session) {}

    JsonNode read(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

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

    Login user() throws Exception {
        String email = UUID.randomUUID() + "@example.test";
        var result = mvc.perform(post("/api/v1/auth/register")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(
                                Map.of("email", email, "password", "StrongPass123!", "fullName", "Test"))))
                .andExpect(status().isCreated())
                .andReturn();
        return new Login(email, read(result).get("id").asText(), login(email, "StrongPass123!"));
    }

    String available() {
        return catalog.find("dell-latitude-7420").orElseThrow().bestOffer().id().toString();
    }

    @Test
    void csrfRegistrationDuplicateAndLogout() throws Exception {
        mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
        Login a = user();
        mvc.perform(get("/api/v1/me").session(a.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("CUSTOMER"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        assertThat(db.queryForObject(
                        "SELECT password_hash FROM app.users WHERE id=?", String.class, UUID.fromString(a.id())))
                .startsWith("$2");
        mvc.perform(post("/api/v1/auth/register")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(
                                Map.of("email", a.email().toUpperCase(), "password", "StrongPass123!"))))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/v1/auth/register")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"new@example.test\",\"password\":\"StrongPass123!\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/auth/logout").session(a.session()).with(csrf()))
                .andExpect(status().isNoContent());
        assertThat(a.session().isInvalid()).isTrue();
    }

    @Test
    void realCsrfTokenWorksAndLoginRotatesSession() throws Exception {
        Login a = user();
        var tokenResult =
                mvc.perform(get("/api/v1/auth/csrf")).andExpect(status().isOk()).andReturn();
        var token = read(tokenResult);
        var session = (MockHttpSession) tokenResult.getRequest().getSession();
        String oldId = session.getId();
        var result = mvc.perform(post("/api/v1/auth/login")
                        .session(session)
                        .header(
                                token.get("headerName").asText(),
                                token.get("token").asText())
                        .param("email", a.email())
                        .param("password", "StrongPass123!"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(result.getRequest().getSession().getId()).isNotEqualTo(oldId);
    }

    @Test
    void cartPersistsAcrossLoginsAndEnforcesOwnerAndAvailability() throws Exception {
        Login a = user(), b = user();
        String offer = available();
        mvc.perform(put("/api/v1/cart/items/" + offer)
                        .session(a.session())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":3}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantity").value(3));
        mvc.perform(get("/api/v1/cart").session(b.session())).andExpect(jsonPath("$.items", hasSize(0)));
        mvc.perform(get("/api/v1/cart").session(login(a.email(), "StrongPass123!")))
                .andExpect(jsonPath("$.items[0].quantity").value(3));
        mvc.perform(put("/api/v1/cart/items/" + offer)
                        .session(a.session())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":100}"))
                .andExpect(status().isBadRequest());
        // Số lẻ không được làm tròn ngầm thành số nguyên.
        mvc.perform(put("/api/v1/cart/items/" + offer)
                        .session(a.session())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":1.5}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/cart").session(a.session()))
                .andExpect(jsonPath("$.items[0].quantity").value(3));
        var unknown = catalog.find("dell-latitude-7420").orElseThrow().offers().stream()
                .filter(o -> o.availability().equals("UNKNOWN"))
                .findFirst()
                .orElseThrow();
        mvc.perform(put("/api/v1/cart/items/" + unknown.id())
                        .session(a.session())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":1}"))
                .andExpect(status().isConflict());
        db.update("UPDATE serving.offers SET active=false WHERE id=?", UUID.fromString(offer));
        try {
            mvc.perform(get("/api/v1/cart").session(a.session()))
                    .andExpect(jsonPath("$.items[0].offer.active").value(false));
        } finally {
            db.update("UPDATE serving.offers SET active=true WHERE id=?", UUID.fromString(offer));
        }
        mvc.perform(delete("/api/v1/cart/items/" + offer).session(a.session()).with(csrf()))
                .andExpect(jsonPath("$.items", hasSize(0)));
        mvc.perform(get("/api/v1/cart")).andExpect(status().isUnauthorized());
    }

    @Test
    void eventRetryOptOutAndInvalidBatchAreHandled() throws Exception {
        Login a = user();
        UUID id = UUID.randomUUID();
        String event = json.writeValueAsString(Map.of(
                "events",
                List.of(Map.of(
                        "id",
                        id,
                        "type",
                        "product_view",
                        "productId",
                        "dell-latitude-7420",
                        "occurredAt",
                        Instant.now().toString(),
                        "path",
                        "/products/dell-latitude-7420",
                        "payload",
                        Map.of()))));
        for (int i = 0; i < 2; i++)
            mvc.perform(post("/api/v1/events")
                            .session(a.session())
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(event))
                    .andExpect(status().isOk());
        assertThat(db.queryForObject("SELECT count(*) FROM app.events WHERE id=?", Long.class, id))
                .isEqualTo(1);
        var offer = catalog.offer(UUID.fromString(available()), false);
        mvc.perform(post("/api/v1/events")
                        .session(a.session())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "events",
                                List.of(Map.of(
                                        "id",
                                        UUID.randomUUID(),
                                        "type",
                                        "add_to_cart",
                                        "offerId",
                                        offer.id(),
                                        "occurredAt",
                                        Instant.now().plusSeconds(1).toString(),
                                        "path",
                                        "/products/dell-latitude-7420",
                                        "payload",
                                        Map.of()))))))
                .andExpect(status().isOk());
        mvc.perform(patch("/api/v1/me")
                        .session(a.session())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Opt out\",\"trackingOptOut\":true}"))
                .andExpect(status().isOk());
        UUID ignored = UUID.randomUUID();
        mvc.perform(post("/api/v1/events")
                        .session(a.session())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(event.replace(id.toString(), ignored.toString())))
                .andExpect(jsonPath("$.ignored").value(true));
        assertThat(db.queryForObject("SELECT count(*) FROM app.events WHERE id=?", Long.class, ignored))
                .isZero();
        String invalid = json.writeValueAsString(Map.of(
                "events",
                List.of(Map.of(
                        "id",
                        UUID.randomUUID(),
                        "type",
                        "outbound_click",
                        "productId",
                        "hp-laserjet",
                        "offerId",
                        available(),
                        "occurredAt",
                        Instant.now().toString(),
                        "payload",
                        Map.of()))));
        mvc.perform(post("/api/v1/events")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalid))
                .andExpect(status().isBadRequest());
        // Lịch sử trả kèm tên để giao diện hiển thị câu dễ hiểu thay cho mã sự kiện.
        String productName = catalog.find("dell-latitude-7420").orElseThrow().name();
        mvc.perform(get("/api/v1/me/events").session(a.session()))
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].type").value("add_to_cart"))
                .andExpect(jsonPath("$[0].productName").value(productName))
                .andExpect(jsonPath("$[0].supplierName").value(offer.supplierName()))
                .andExpect(jsonPath("$[1].type").value("product_view"))
                .andExpect(jsonPath("$[1].productName").value(productName))
                .andExpect(jsonPath("$[1].supplierName").value(nullValue()));
    }

    @Test
    void recommendationStoresInputsSnapshotAndRejectsCrossAccountRead() throws Exception {
        Login a = user(), b = user();
        String body =
                "{\"categoryId\":\"laptop\",\"maxBudget\":\"30000000.00\",\"needsText\":\"học tập\",\"preferences\":{\"ram\":\"32GB\"}}";
        var response = read(mvc.perform(post("/api/v1/recommendations")
                        .session(a.session())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FALLBACK"))
                .andExpect(jsonPath("$.personalized").value(false))
                .andReturn());
        assertThat(response.get("items").size()).isPositive();
        for (var item : response.get("items")) {
            // Trang đề xuất hiển thị tên, không chỉ mã.
            var offer = catalog.offer(UUID.fromString(item.get("offerId").asText()), true);
            assertThat(item.get("productName").asText())
                    .isEqualTo(catalog.find(offer.productId()).orElseThrow().name());
            assertThat(item.get("supplierName").asText()).isEqualTo(offer.supplierName());
            assertThat(item.get("variantName").asText()).isNotBlank();
            assertThat(item.get("score").isNull()).isTrue();
            assertThat(item.get("priceSnapshot").isTextual()).isTrue();
            assertThat(new BigDecimal(item.get("priceSnapshot").asText()))
                    .isLessThanOrEqualTo(new BigDecimal("30000000"));
            var specs = db.queryForObject(
                    "SELECT specs->>'ram' FROM serving.product_variants WHERE id=?",
                    String.class,
                    UUID.fromString(item.get("variantId").asText()));
            assertThat(specs).isEqualTo("32GB");
        }
        String id = response.get("requestId").asText();
        mvc.perform(get("/api/v1/recommendations/" + id).session(b.session())).andExpect(status().isNotFound());
        var item = response.get("items").get(0);
        // Trang cá nhân cần tên để hiển thị, không chỉ mã.
        var firstOffer = catalog.offer(UUID.fromString(item.get("offerId").asText()), true);
        mvc.perform(get("/api/v1/recommendations/" + id).session(a.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].product_name")
                        .value(catalog.find(firstOffer.productId())
                                .orElseThrow()
                                .name()))
                .andExpect(jsonPath("$.items[0].supplier_name").value(firstOffer.supplierName()))
                .andExpect(jsonPath("$.items[0].variant_name").isNotEmpty());
        mvc.perform(get("/api/v1/recommendations").session(a.session()))
                .andExpect(jsonPath("$[0].category_name").value("Laptop"))
                .andExpect(
                        jsonPath("$[0].item_count").value(response.get("items").size()));
        UUID offer = UUID.fromString(item.get("offerId").asText());
        BigDecimal old = db.queryForObject("SELECT price FROM serving.offers WHERE id=?", BigDecimal.class, offer);
        db.update("UPDATE serving.offers SET price=price-100 WHERE id=?", offer);
        try {
            assertThat(db.queryForObject(
                            "SELECT price_snapshot FROM app.recommendation_results WHERE request_id=? AND offer_id=?",
                            BigDecimal.class,
                            UUID.fromString(id),
                            offer))
                    .isEqualByComparingTo(old);
        } finally {
            db.update("UPDATE serving.offers SET price=? WHERE id=?", old, offer);
        }
        mvc.perform(post("/api/v1/recommendations")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maxBudget\":\"0.00\"}"))
                .andExpect(jsonPath("$.items", hasSize(0)));
        mvc.perform(post("/api/v1/recommendations")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maxBudget\":\"1.001\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void chatPersistsInSequenceAndHidesOtherUsersConversations() throws Exception {
        Login a = user(), b = user();
        var created = read(mvc.perform(post("/api/v1/conversations")
                        .session(a.session())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Laptop\"}"))
                .andExpect(status().isOk())
                .andReturn());
        String id = created.get("id").asText();
        for (int i = 0; i < 2; i++)
            mvc.perform(post("/api/v1/conversations/" + id + "/messages")
                            .session(a.session())
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"content\":\"Laptop học tập\"}"))
                    .andExpect(status().isOk());
        mvc.perform(get("/api/v1/conversations/" + id + "/messages").session(login(a.email(), "StrongPass123!")))
                .andExpect(jsonPath("$", hasSize(4)))
                .andExpect(jsonPath("$[3].sequenceNo").value(4))
                .andExpect(jsonPath("$[1].products", hasSize(3)));
        mvc.perform(get("/api/v1/conversations/" + id + "/messages").session(b.session()))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/conversations/" + id + "/messages")
                        .session(b.session())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"hello\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void adminLockTakesEffectInExistingSession() throws Exception {
        Login a = user();
        MockHttpSession admin = login("admin@example.test", "DemoAdmin123!");
        mvc.perform(get("/api/v1/admin/dashboard").session(a.session())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/users").session(admin))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("password_hash"))));
        mvc.perform(patch("/api/v1/admin/users/" + a.id())
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"CUSTOMER\",\"status\":\"LOCKED\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/me").session(a.session())).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/login")
                        .with(csrf())
                        .param("email", a.email())
                        .param("password", "StrongPass123!"))
                .andExpect(status().isUnauthorized());
        String adminId = read(mvc.perform(get("/api/v1/me").session(admin)).andReturn())
                .get("id")
                .asText();
        mvc.perform(patch("/api/v1/admin/users/" + adminId)
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"CUSTOMER\",\"status\":\"LOCKED\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void adminCanBrowseButNotUseShoppingFeatures() throws Exception {
        // Đăng nhập trả về vai trò để giao diện đưa admin thẳng tới trang quản trị.
        mvc.perform(post("/api/v1/auth/login")
                        .with(csrf())
                        .param("email", "admin@example.test")
                        .param("password", "DemoAdmin123!"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"));
        MockHttpSession admin = login("admin@example.test", "DemoAdmin123!");
        // Xem cửa hàng vẫn được, để kiểm tra catalog.
        mvc.perform(get("/products").session(admin)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/products/dell-latitude-7420").session(admin)).andExpect(status().isOk());
        // Chức năng mua sắm dành cho khách hàng.
        mvc.perform(get("/api/v1/cart").session(admin)).andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/cart/items/" + available())
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":1}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(containsString("quản trị")));
        mvc.perform(post("/api/v1/conversations")
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"x\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/recommendations")
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"preferences\":{}}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/recommendations").session(admin)).andExpect(status().isForbidden());
        mvc.perform(get("/cart").session(admin)).andExpect(status().isForbidden());
        // Hành vi của admin không được ghi vào dữ liệu gửi sang DE.
        UUID id = UUID.randomUUID();
        mvc.perform(post("/api/v1/events")
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "events",
                                List.of(Map.of(
                                        "id",
                                        id,
                                        "type",
                                        "product_view",
                                        "productId",
                                        "dell-latitude-7420",
                                        "occurredAt",
                                        Instant.now().toString(),
                                        "path",
                                        "/products/dell-latitude-7420",
                                        "payload",
                                        Map.of()))))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ignored").value(true));
        assertThat(db.queryForObject("SELECT count(*) FROM app.events WHERE id=?", Long.class, id))
                .isZero();
        // Khách hàng và khách chưa đăng nhập không bị ảnh hưởng.
        Login customer = user();
        mvc.perform(get("/api/v1/cart").session(customer.session())).andExpect(status().isOk());
        mvc.perform(post("/api/v1/recommendations")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"preferences\":{}}"))
                .andExpect(status().isOk());
    }

    @Test
    void variantsHistoryAndRedirectUseStoredData() throws Exception {
        var p = catalog.find("dell-latitude-7420").orElseThrow();
        var other = catalog.find("swift-go-14").orElseThrow();
        mvc.perform(get("/api/v1/products/" + p.id())
                        .param("variantId", other.selectedVariantId().toString()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/offers/" + available() + "/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));
        mvc.perform(get("/api/v1/offers/" + available() + "/redirect"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", startsWith("https://example.com/")));
        mvc.perform(get("/api/v1/products").param("page", "2147483647").param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void migrationUsesDecimalAndEnforcesConstraints() {
        assertThat(db.queryForObject(
                        "SELECT count(*) FROM information_schema.tables WHERE table_schema IN ('serving','app')",
                        Long.class))
                .isEqualTo(15);
        assertThat(db.queryForObject("SELECT count(*) FROM serving.suppliers", Long.class))
                .isEqualTo(6);
        assertThat(db.queryForObject(
                        "SELECT numeric_scale FROM information_schema.columns WHERE table_schema='serving' AND table_name='offers' AND column_name='price'",
                        Integer.class))
                .isEqualTo(2);
        assertThatThrownBy(
                        () -> db.update("UPDATE serving.offers SET price=-1 WHERE id=?", UUID.fromString(available())))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> db.update(
                        "INSERT INTO serving.price_history(offer_id,recorded_at,price,availability) VALUES (?,now(),1,'WRONG')",
                        UUID.fromString(available())))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
}
