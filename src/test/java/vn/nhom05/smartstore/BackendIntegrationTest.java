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
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.ApplicationRunner;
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
    @Qualifier("seedAccounts")
    ApplicationRunner seedAccounts;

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

    /** Số di động ngẫu nhiên, chưa ai dùng trong lượt kiểm thử. */
    static String phone() {
        return String.format(
                "09%08d", java.util.concurrent.ThreadLocalRandom.current().nextInt(100_000_000));
    }

    /** Tài khoản khách mới đã xác thực email và số điện thoại (luồng nhập mã có kiểm thử riêng ở AccountVerificationTest). */
    Login user() throws Exception {
        String email = UUID.randomUUID() + "@example.test";
        var result = mvc.perform(post("/api/v1/auth/register")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "email", email, "phone", phone(), "password", "StrongPass123!", "fullName", "Test"))))
                .andExpect(status().isCreated())
                .andReturn();
        db.update("UPDATE app.users SET email_verified_at=now(), phone_verified_at=now() WHERE email=?", email);
        return new Login(email, read(result).get("id").asText(), login(email, "StrongPass123!"));
    }

    /** Mã sản phẩm đầu tiên khớp từ khóa (mã do pipeline cấp nên test không viết cứng). */
    String productId(String query) {
        return catalog.page(query, "", "featured", false, 0, 1)
                .items()
                .getFirst()
                .id();
    }

    String laptopId() {
        return productId("Dell Latitude 7420 16GB");
    }

    String available() {
        return catalog.product(laptopId()).bestOffer().id();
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
                        .content(json.writeValueAsString(Map.of(
                                "email", a.email().toUpperCase(), "phone", phone(), "password", "StrongPass123!"))))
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
        var unknown = catalog.product(laptopId()).offers().stream()
                .filter(o -> o.availability().equals("UNKNOWN"))
                .findFirst()
                .orElseThrow();
        mvc.perform(put("/api/v1/cart/items/" + unknown.id())
                        .session(a.session())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":1}"))
                .andExpect(status().isConflict());
        // is_active=false của listing là cờ chất lượng bản Gold, không phải ngừng bán: món vẫn hiển thị và mua được.
        db.update("UPDATE public.product_listings SET is_active=false WHERE listing_key=?", Long.valueOf(offer));
        try {
            mvc.perform(get("/api/v1/cart").session(a.session()))
                    .andExpect(jsonPath("$.items[0].offer.active").value(true))
                    .andExpect(jsonPath("$.items[0].productName")
                            .value(catalog.product(laptopId()).name()));
        } finally {
            db.update("UPDATE public.product_listings SET is_active=true WHERE listing_key=?", Long.valueOf(offer));
        }
        // Nhà bán bị tắt hẳn (retailers.is_active=false): món vẫn nằm trong giỏ nhưng đánh dấu ngừng hiển thị.
        db.update(
                "UPDATE public.retailers SET is_active=false WHERE retailer_key="
                        + "(SELECT retailer_key FROM public.product_listings WHERE listing_key=?)",
                Long.valueOf(offer));
        try {
            mvc.perform(get("/api/v1/cart").session(a.session()))
                    .andExpect(jsonPath("$.items[0].offer.active").value(false));
        } finally {
            db.update(
                    "UPDATE public.retailers SET is_active=true WHERE retailer_key="
                            + "(SELECT retailer_key FROM public.product_listings WHERE listing_key=?)",
                    Long.valueOf(offer));
        }
        mvc.perform(put("/api/v1/cart/items/not-a-key")
                        .session(a.session())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":1}"))
                .andExpect(status().isNotFound());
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
                        laptopId(),
                        "occurredAt",
                        Instant.now().toString(),
                        "path",
                        "/products/" + laptopId(),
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
        var offer = catalog.offer(available(), false);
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
                                        "/products/" + laptopId(),
                                        "payload",
                                        Map.of()))))))
                .andExpect(status().isOk());
        // Phần tử null trong batch là dữ liệu sai: 400, không phải lỗi máy chủ.
        mvc.perform(post("/api/v1/events")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"events\":[null]}"))
                .andExpect(status().isBadRequest());
        // Không còn khóa ngoại tới catalog: mã sản phẩm lạ bị service từ chối.
        for (String bad : new String[] {"999999", "dell-latitude-7420"})
            mvc.perform(post("/api/v1/events")
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(event.replace(laptopId(), bad)
                                    .replace(id.toString(), UUID.randomUUID().toString())))
                    .andExpect(status().isBadRequest());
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
                        productId("HP LaserJet"),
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
        String productName = catalog.product(laptopId()).name();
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
                "{\"categoryId\":\"2\",\"maxBudget\":\"30000000.00\",\"needsText\":\"học tập\",\"preferences\":{\"ram\":\"32GB\"}}";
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
            var offer = catalog.offer(item.get("offerId").asText(), true);
            assertThat(item.get("productName").asText())
                    .isEqualTo(catalog.find(offer.productId()).orElseThrow().name());
            assertThat(item.get("supplierName").asText()).isEqualTo(offer.supplierName());
            assertThat(item.get("score").isNull()).isTrue();
            assertThat(item.get("priceSnapshot").isTextual()).isTrue();
            assertThat(new BigDecimal(item.get("priceSnapshot").asText()))
                    .isLessThanOrEqualTo(new BigDecimal("30000000"));
            // Bộ lọc RAM đọc thông số thô "Dung lượng RAM" của pipeline.
            var ram = db.queryForObject(
                    "SELECT raw_value FROM public.product_specifications WHERE product_key=? AND spec_name='Dung lượng RAM'",
                    String.class,
                    Long.valueOf(item.get("productId").asText()));
            assertThat(ram).isEqualTo("32GB");
        }
        String id = response.get("requestId").asText();
        mvc.perform(get("/api/v1/recommendations/" + id).session(b.session())).andExpect(status().isNotFound());
        var item = response.get("items").get(0);
        // Trang cá nhân cần tên để hiển thị, không chỉ mã.
        var firstOffer = catalog.offer(item.get("offerId").asText(), true);
        mvc.perform(get("/api/v1/recommendations/" + id).session(a.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].product_name")
                        .value(catalog.find(firstOffer.productId())
                                .orElseThrow()
                                .name()))
                .andExpect(jsonPath("$.items[0].supplier_name").value(firstOffer.supplierName()));
        mvc.perform(get("/api/v1/recommendations").session(a.session()))
                .andExpect(jsonPath("$[0].category_name").value("Laptop"))
                .andExpect(
                        jsonPath("$[0].item_count").value(response.get("items").size()));
        String offer = item.get("offerId").asText();
        String current = "SELECT price FROM public.product_listing_snapshots WHERE listing_key=? AND is_current";
        BigDecimal old = db.queryForObject(current, BigDecimal.class, Long.valueOf(offer));
        db.update(
                "UPDATE public.product_listing_snapshots SET price=price-100 WHERE listing_key=? AND is_current",
                Long.valueOf(offer));
        try {
            assertThat(db.queryForObject(
                            "SELECT price_snapshot FROM app.recommendation_results WHERE request_id=? AND listing_key=?",
                            BigDecimal.class,
                            UUID.fromString(id),
                            offer))
                    .isEqualByComparingTo(old);
        } finally {
            db.update(
                    "UPDATE public.product_listing_snapshots SET price=? WHERE listing_key=? AND is_current",
                    old,
                    Long.valueOf(offer));
        }
        // Nhóm lớn (Máy tính = 1) gồm cả danh mục con; danh mục không tồn tại báo 400.
        var computers = read(mvc.perform(post("/api/v1/recommendations")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoryId\":\"1\"}"))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(computers.get("items").size()).isPositive();
        for (var result : computers.get("items"))
            assertThat(catalog.product(result.get("productId").asText()).categoryId())
                    .isIn("2", "3");
        mvc.perform(post("/api/v1/recommendations")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoryId\":\"999\"}"))
                .andExpect(status().isBadRequest());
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
        // RAM/ổ cứng chỉ nhận dạng 16GB, 1TB (không có ký tự đại diện như % để "khớp mọi thứ").
        for (String ram : new String[] {"%", "16", "DDR4"})
            mvc.perform(post("/api/v1/recommendations")
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"preferences\":{\"ram\":\"" + ram + "\"}}"))
                    .andExpect(status().isBadRequest());
    }

    @Test
    void changePasswordNeedsTheCurrentPasswordAndAMatchingConfirmation() throws Exception {
        Login a = user();
        String path = "/api/v1/me/password";
        for (String body : new String[] {
            "{\"currentPassword\":\"wrong-pass\",\"newPassword\":\"NewPass456!\",\"confirmPassword\":\"NewPass456!\"}",
            "{\"currentPassword\":\"StrongPass123!\",\"newPassword\":\"NewPass456!\",\"confirmPassword\":\"Other456!\"}",
            "{\"currentPassword\":\"StrongPass123!\",\"newPassword\":\"short\",\"confirmPassword\":\"short\"}",
            "{\"currentPassword\":\"StrongPass123!\",\"newPassword\":\"StrongPass123!\","
                    + "\"confirmPassword\":\"StrongPass123!\"}"
        })
            mvc.perform(put(path)
                            .session(a.session())
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest());
        mvc.perform(put(path)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(put(path)
                        .session(a.session())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"StrongPass123!\",\"newPassword\":\"NewPass456!\","
                                + "\"confirmPassword\":\"NewPass456!\"}"))
                .andExpect(status().isNoContent());
        // Phiên đang dùng vẫn giữ; lần đăng nhập sau chỉ nhận mật khẩu mới.
        mvc.perform(get("/api/v1/me").session(a.session())).andExpect(status().isOk());
        login(a.email(), "NewPass456!");
        mvc.perform(post("/api/v1/auth/login")
                        .with(csrf())
                        .param("email", a.email())
                        .param("password", "StrongPass123!"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void changeEmailNeedsThePasswordAFreeAddressACodeAndIsBlockedForDemoAccounts() throws Exception {
        Login a = user();
        Login other = user();
        String path = "/api/v1/me/email";
        String newEmail = "Moi-" + UUID.randomUUID() + "@Example.test";
        mvc.perform(put(path)
                        .session(a.session())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", newEmail, "currentPassword", "sai-mat-khau"))))
                .andExpect(status().isBadRequest());
        // Email của tài khoản khác (không phân biệt hoa thường): 409.
        mvc.perform(put(path)
                        .session(a.session())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(
                                Map.of("email", other.email().toUpperCase(), "currentPassword", "StrongPass123!"))))
                .andExpect(status().isConflict());
        // Bước 1: gửi mã tới email mới; email chưa đổi cho tới khi nhập đúng mã.
        String code = read(mvc.perform(put(path)
                                .session(a.session())
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(
                                        Map.of("email", newEmail, "currentPassword", "StrongPass123!"))))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.channel").value("EMAIL"))
                        .andExpect(jsonPath("$.target").value(matchesPattern("^mo\\*\\*\\*@example\\.test$")))
                        .andReturn())
                .get("revealedCode")
                .asText();
        mvc.perform(get("/api/v1/me").session(a.session()))
                .andExpect(jsonPath("$.email").value(a.email()));
        mvc.perform(post(path + "/confirm")
                        .session(a.session())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + (code.equals("000000") ? "111111" : "000000") + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("Còn 4 lần thử")));
        // Bước 2: mã đúng thì đổi email, đã xác thực. Phiên gắn với mã tài khoản nên vẫn dùng được.
        mvc.perform(post(path + "/confirm")
                        .session(a.session())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(newEmail.toLowerCase()))
                .andExpect(jsonPath("$.emailVerified").value(true));
        login(newEmail, "StrongPass123!");
        // Tài khoản thử cố định không đổi được email (mỗi lần khởi động web đưa về như cũ).
        mvc.perform(put(path)
                        .session(login("customer@example.test", "DemoCustomer123!"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "email",
                                "khac-" + UUID.randomUUID() + "@example.test",
                                "currentPassword",
                                "DemoCustomer123!"))))
                .andExpect(status().isConflict());
    }

    @Test
    void cartKeepsUnavailableItemsLastAndOutOfTheTotal() throws Exception {
        Login a = user();
        String offer = available();
        mvc.perform(put("/api/v1/cart/items/" + offer)
                        .session(a.session())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":1}"))
                .andExpect(status().isOk())
                // Tiền luôn là chuỗi đúng 2 số lẻ, dù cột giá của bản sao dev không giới hạn số lẻ.
                .andExpect(jsonPath("$.total").value(matchesPattern("^\\d+\\.\\d{2}$")));
        String total = json.readTree(mvc.perform(get("/api/v1/cart").session(a.session()))
                        .andReturn()
                        .getResponse()
                        .getContentAsString())
                .get("total")
                .asText();
        // Pipeline nạp lại với mã mới: listing 999999999 không còn trong catalog. Món vẫn được giữ (không xóa), xếp
        // cuối, không tính vào tổng; khách tự xóa.
        db.update(
                "INSERT INTO app.cart_items(cart_id,listing_key,quantity) SELECT id,'999999999',3 FROM app.carts WHERE user_id=?",
                UUID.fromString(a.id()));
        mvc.perform(get("/api/v1/cart").session(a.session()))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].available").value(true))
                .andExpect(jsonPath("$.items[1].offerId").value("999999999"))
                .andExpect(jsonPath("$.items[1].available").value(false))
                .andExpect(jsonPath("$.items[1].offer").doesNotExist())
                .andExpect(jsonPath("$.unavailableItems").value(1))
                .andExpect(jsonPath("$.completeTotal").value(false))
                .andExpect(jsonPath("$.quantity").value(4))
                .andExpect(jsonPath("$.total").value(total));
        assertThat(db.queryForObject(
                        "SELECT count(*) FROM app.cart_items WHERE listing_key='999999999'", Integer.class))
                .isOne();
        // Nhà bán báo hết hàng: món chuyển xuống mục không khả dụng; có hàng lại thì tự mua được lại.
        String hetHang =
                "UPDATE public.product_listing_snapshots SET stock_quantity=? WHERE listing_key=? AND is_current";
        Integer stock = db.queryForObject(
                "SELECT stock_quantity FROM public.product_listing_snapshots WHERE listing_key=? AND is_current",
                Integer.class,
                Long.valueOf(offer));
        db.update(hetHang, 0, Long.valueOf(offer));
        try {
            mvc.perform(get("/api/v1/cart").session(a.session()))
                    .andExpect(jsonPath("$.unavailableItems").value(2))
                    .andExpect(jsonPath("$.total").value("0.00"));
        } finally {
            db.update(hetHang, stock, Long.valueOf(offer));
        }
        mvc.perform(delete("/api/v1/cart/items/999999999").session(a.session()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unavailableItems").value(0))
                .andExpect(jsonPath("$.completeTotal").value(true))
                .andExpect(jsonPath("$.total").value(total));
    }

    @Test
    void adminCatalogStatusCountsEveryListingOfASupplier() throws Exception {
        // is_active=false là cờ chất lượng của bản Gold (nguồn crawl lỗi làm cả nguồn thành false), không phải ngừng
        // bán:
        // số chào bán ở trang quản trị vẫn khớp trang nhà bán và không giảm.
        long fptShop = catalog.suppliers().stream()
                .filter(s -> s.id().equals("5"))
                .findFirst()
                .orElseThrow()
                .listingCount();
        db.update("UPDATE public.product_listings SET is_active=false WHERE retailer_key=5");
        try {
            mvc.perform(get("/api/v1/admin/catalog-status").session(login("admin@example.test", "DemoAdmin123!")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[?(@.id=='5')].offers").value(contains((int) fptShop)))
                    .andExpect(jsonPath("$[?(@.id=='5')].last_crawled_at").value(contains(notNullValue())));
        } finally {
            db.update("UPDATE public.product_listings SET is_active=true WHERE retailer_key=5");
        }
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
    void demoAccountsAreRestoredOnStartup() throws Exception {
        // Lỡ khóa, đổi quyền hay đổi mật khẩu tài khoản thử khi test: khởi động lại là về như cũ.
        db.update(
                "UPDATE app.users SET role='ADMIN', status='LOCKED', password_hash='x' WHERE email=?",
                "customer@example.test");
        seedAccounts.run(null);
        assertThat(db.queryForMap("SELECT role, status FROM app.users WHERE email=?", "customer@example.test"))
                .containsEntry("role", "CUSTOMER")
                .containsEntry("status", "ACTIVE");
        mvc.perform(get("/api/v1/me").session(login("customer@example.test", "DemoCustomer123!")))
                .andExpect(jsonPath("$.role").value("CUSTOMER"));
        mvc.perform(get("/api/v1/admin/dashboard").session(login("admin@example.test", "DemoAdmin123!")))
                .andExpect(status().isOk());
        // Không ghi gì khi tài khoản đã đúng (mật khẩu không bị băm lại mỗi lần khởi động).
        String hash = db.queryForObject(
                "SELECT password_hash FROM app.users WHERE email=?", String.class, "customer@example.test");
        seedAccounts.run(null);
        assertThat(db.queryForObject(
                        "SELECT password_hash FROM app.users WHERE email=?", String.class, "customer@example.test"))
                .isEqualTo(hash);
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
        mvc.perform(get("/api/v1/products/" + laptopId()).session(admin)).andExpect(status().isOk());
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
                                        laptopId(),
                                        "occurredAt",
                                        Instant.now().toString(),
                                        "path",
                                        "/products/" + laptopId(),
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
    void historyRedirectAndPagingUseStoredData() throws Exception {
        mvc.perform(get("/api/v1/products/" + laptopId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offers", hasSize(6)))
                .andExpect(jsonPath("$.variants").doesNotExist());
        mvc.perform(get("/api/v1/offers/" + available() + "/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));
        mvc.perform(get("/api/v1/offers/" + available() + "/redirect"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", startsWith("https://example.com/")));
        mvc.perform(get("/api/v1/products").param("page", "99999").param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.total")
                        .value(23)); // 20 mẫu + 1 model ở 2 nhà bán (V5_2) + 2 sản phẩm có tin trùng (V5_4)
        mvc.perform(get("/api/v1/products").param("page", "2147483647")).andExpect(status().isBadRequest());
    }

    @Test
    void migrationsCreateAppTablesAndDevCatalogMirrorsProduction() {
        // Flyway tạo 12 bảng của web trong app: 9 bảng của V1, verification_codes (V6), explicit_profiles (V7),
        // favorites
        // (V8). Schema serving cũ vẫn còn nhưng web không đọc nữa.
        assertThat(db.queryForObject(
                        "SELECT count(*) FROM information_schema.tables WHERE table_schema='app' AND table_type='BASE TABLE'",
                        Long.class))
                .isEqualTo(12);
        assertThat(db.queryForList(
                        "SELECT column_name FROM information_schema.columns WHERE table_schema='app' AND table_name='users'",
                        String.class))
                .contains("phone", "email_verified_at", "phone_verified_at");
        // Dev/test dựng catalog cùng cấu trúc public của database dùng chung: khóa bigint và product_catalog_current.
        assertThat(db.queryForList(
                        "SELECT table_name FROM information_schema.columns WHERE table_schema='public'"
                                + " AND column_name IN ('product_key','listing_key') AND data_type='bigint'",
                        String.class))
                .contains("products", "product_listings", "product_specifications", "product_listing_snapshots");
        assertThat(db.queryForObject("SELECT count(*) FROM public.product_catalog_current", Long.class))
                .isEqualTo(20);
        assertThat(db.queryForObject(
                        "SELECT numeric_scale FROM information_schema.columns WHERE table_schema='app' AND table_name='recommendation_results' AND column_name='price_snapshot'",
                        Integer.class))
                .isEqualTo(2);
        UUID owner = db.queryForObject(
                "INSERT INTO app.users(email,password_hash) VALUES (?, 'x') RETURNING id",
                UUID.class,
                UUID.randomUUID() + "@example.test");
        UUID cart = db.queryForObject("INSERT INTO app.carts(user_id) VALUES (?) RETURNING id", UUID.class, owner);
        // Hồ sơ sở thích: database cũng chặn 0 hoặc 3 lĩnh vực và mã ngân sách lạ, phòng khi service bỏ sót.
        for (String[] bad : new String[][] {{"[]", null}, {"[\"a\",\"b\",\"c\"]", null}, {"[\"gaming\"]", "free"}})
            assertThatThrownBy(() -> db.update(
                            "INSERT INTO app.explicit_profiles(user_id,domains,budget_band) VALUES (?,?::jsonb,?)",
                            owner,
                            bad[0],
                            bad[1]))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() ->
                        db.update("INSERT INTO app.cart_items(cart_id,listing_key,quantity) VALUES (?,'1',0)", cart))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
}
