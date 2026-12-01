package vn.nhom05.smartstore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import vn.nhom05.smartstore.product.dto.Category;
import vn.nhom05.smartstore.product.service.CatalogService;

/** Khảo sát sở thích (Explicit Profile v1): bắt buộc một lần, sửa được, kiểm tra mã, API nội bộ cho AI. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ExplicitProfileTest {
    /** Trùng app.explicit-profile.service-token trong application-test.yml. */
    static final String TOKEN = "test-explicit-profile-token-0123456789";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcTemplate db;

    @Autowired
    CatalogService catalog;

    record Login(String id, String email, MockHttpSession session) {}

    JsonNode read(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/v1/auth/login")
                        .with(csrf())
                        .param("email", email)
                        .param("password", password))
                .andExpect(status().isOk());
    }

    MockHttpSession session(ResultActions login) {
        return (MockHttpSession) login.andReturn().getRequest().getSession(false);
    }

    /** Khách hàng mới đã xác thực (luồng nhập mã kiểm thử ở AccountVerificationTest). */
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
        return new Login(read(created).get("id").asText(), email, session(login(email, "StrongPass123!")));
    }

    ResultActions save(MockHttpSession session, Map<String, Object> body) throws Exception {
        return mvc.perform(put("/api/v1/me/explicit-profile")
                .session(session)
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }

    static Map<String, Object> answers(
            List<String> domains, List<String> brands, List<String> categories, String budgetBand) {
        Map<String, Object> body = new HashMap<>();
        body.put("domains", domains);
        body.put("preferred_brands", brands);
        body.put("preferred_categories", categories);
        body.put("budget_band", budgetBand);
        return body;
    }

    /** Danh mục và thương hiệu có thật trong catalog mẫu (mã do pipeline cấp nên test không viết cứng). */
    String category(int index) {
        return catalog.categories().stream()
                .filter(c -> c.code() != null)
                .map(Category::code)
                .toList()
                .get(index);
    }

    String brand(int index) {
        return catalog.brands().get(index).code();
    }

    ResultActions forAi(String id, String authorization) throws Exception {
        var request = get("/api/v1/internal/subjects/" + id + "/explicit-profile");
        if (authorization != null) request.header(HttpHeaders.AUTHORIZATION, authorization);
        return mvc.perform(request);
    }

    @Test
    void newCustomerMustAnswerOnceThenCanChangeAnswers() throws Exception {
        Login a = customer();
        login(a.email(), "StrongPass123!")
                .andExpect(jsonPath("$.explicitProfileCompleted").value(false));
        mvc.perform(get("/api/v1/me").session(a.session()))
                .andExpect(jsonPath("$.explicitProfileCompleted").value(false));
        mvc.perform(get("/api/v1/me/explicit-profile").session(a.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.completed").value(false))
                .andExpect(jsonPath("$.profile_version").value(0))
                .andExpect(jsonPath("$.domains.length()").value(0))
                .andExpect(jsonPath("$.budget_band").doesNotExist());

        save(
                        a.session(),
                        answers(
                                List.of("education", "content_creation"),
                                List.of(brand(0)),
                                List.of(category(0)),
                                "15m_20m"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.completed").value(true))
                .andExpect(jsonPath("$.profile_version").value(1))
                .andExpect(jsonPath("$.domains[0].code").value("education"))
                .andExpect(jsonPath("$.domains[0].label").value("Giáo dục"))
                .andExpect(jsonPath("$.domains[0].priority").value(1))
                .andExpect(jsonPath("$.domains[1].priority").value(2))
                .andExpect(jsonPath("$.preferred_brands[0].code").value(brand(0)))
                .andExpect(jsonPath("$.preferred_brands[0].priority").doesNotExist())
                .andExpect(jsonPath("$.preferred_categories[0].code").value(category(0)))
                .andExpect(jsonPath("$.budget_band.label").value("15–20 triệu"))
                .andExpect(jsonPath("$.budget_band.min_vnd").value(15_000_000))
                .andExpect(jsonPath("$.budget_band.max_vnd").value(20_000_000));
        mvc.perform(get("/api/v1/me").session(a.session()))
                .andExpect(jsonPath("$.explicitProfileCompleted").value(true));
        login(a.email(), "StrongPass123!")
                .andExpect(jsonPath("$.explicitProfileCompleted").value(true));

        // Sửa ở trang cá nhân: thay toàn bộ câu trả lời, phiên bản tăng; bỏ trống thương hiệu/danh mục được.
        save(a.session(), answers(List.of("gaming"), List.of(), List.of(), "flexible"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profile_version").value(2))
                .andExpect(jsonPath("$.domains.length()").value(1))
                .andExpect(jsonPath("$.preferred_brands.length()").value(0))
                .andExpect(jsonPath("$.budget_band.min_vnd").doesNotExist());

        // Người khác không thấy hồ sơ này: mỗi tài khoản đọc hồ sơ của chính mình theo phiên.
        Login b = customer();
        mvc.perform(get("/api/v1/me/explicit-profile").session(b.session()))
                .andExpect(jsonPath("$.completed").value(false));
    }

    @Test
    void onlyCustomersHaveASurvey() throws Exception {
        MockHttpSession admin = session(login("admin@example.test", "DemoAdmin123!")
                .andExpect(jsonPath("$.explicitProfileCompleted").value(true)));
        mvc.perform(get("/api/v1/me/explicit-profile").session(admin)).andExpect(status().isForbidden());
        mvc.perform(get("/onboarding").session(admin)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/me/explicit-profile")).andExpect(status().isUnauthorized());
        mvc.perform(get("/onboarding")).andExpect(redirectedUrl("/login"));
        mvc.perform(get("/profile/preferences")).andExpect(redirectedUrl("/login"));
        Login a = customer();
        mvc.perform(get("/onboarding").session(a.session()))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(containsString("id=\"preferences-form\"")));
        mvc.perform(get("/profile/preferences").session(a.session())).andExpect(status().isOk());
    }

    @Test
    void optionsUseFixedDomainsAndBudgetsAndTheCatalogForCategoriesAndBrands() throws Exception {
        Login a = customer();
        mvc.perform(get("/api/v1/me/explicit-profile/options").session(a.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.domains.length()").value(11))
                .andExpect(jsonPath("$.domains[0].code").value("education"))
                .andExpect(jsonPath("$.domains[0].description").isString())
                .andExpect(jsonPath("$.budget_bands.length()").value(7))
                .andExpect(jsonPath("$.budget_bands[6].code").value("flexible"))
                .andExpect(jsonPath("$.limits.max_domains").value(2))
                .andExpect(jsonPath("$.limits.max_brands").value(3))
                .andExpect(jsonPath("$.limits.max_categories").value(4))
                .andExpect(jsonPath("$.categories[*].code", hasItem(category(0))))
                .andExpect(jsonPath("$.categories[0].product_count").isNumber())
                .andExpect(jsonPath("$.brands[*].code", hasItem("dell")))
                .andExpect(jsonPath("$.brands[-1:].code", hasItem("other")));
    }

    @Test
    void invalidAnswersAreRejectedAndNothingIsSaved() throws Exception {
        Login a = customer();
        String b0 = brand(0), b1 = brand(1), b2 = brand(2), b3 = brand(3);
        List<Map<String, Object>> invalid = List.of(
                answers(List.of(), List.of(), List.of(), "flexible"),
                answers(null, List.of(), List.of(), "flexible"),
                answers(List.of("education", "gaming", "design"), List.of(), List.of(), null),
                answers(List.of("gaming", "gaming"), List.of(), List.of(), null),
                answers(List.of("astronaut"), List.of(), List.of(), null),
                answers(List.of("gaming"), List.of(b0, b1, b2, b3), List.of(), null),
                answers(List.of("gaming"), List.of("not-a-brand"), List.of(), null),
                answers(List.of("gaming"), List.of(), List.of("no-such-category"), null),
                answers(List.of("gaming"), List.of(), List.of(category(0), category(0)), null),
                answers(List.of("gaming"), List.of(), List.of(), "free"));
        for (Map<String, Object> body : invalid) save(a.session(), body).andExpect(status().isBadRequest());
        Map<String, Object> unknownField = answers(List.of("gaming"), List.of(), List.of(), null);
        unknownField.put("user_id", UUID.randomUUID().toString());
        save(a.session(), unknownField).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/me/explicit-profile").session(a.session()))
                .andExpect(jsonPath("$.completed").value(false));
        // Thương hiệu "other" lưu được (không có trong catalog nhưng không chặn người dùng).
        save(a.session(), answers(List.of("general"), List.of("other"), List.of(), null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.preferred_brands[0].label").value("Khác"))
                .andExpect(jsonPath("$.budget_band").doesNotExist());
    }

    @Test
    void aiReadsCodesOnlyWithTheServiceToken() throws Exception {
        Login a = customer();
        save(
                        a.session(),
                        answers(
                                List.of("software_development", "gaming"),
                                List.of(brand(0)),
                                List.of(category(0)),
                                "over_50m"))
                .andExpect(status().isOk());
        forAi(a.id(), null).andExpect(status().isUnauthorized());
        forAi(a.id(), "Bearer wrong-token-wrong-token-wrong-token").andExpect(status().isUnauthorized());
        // Phiên đăng nhập của khách không thay được token dịch vụ.
        mvc.perform(get("/api/v1/internal/subjects/" + a.id() + "/explicit-profile")
                        .session(a.session()))
                .andExpect(status().isUnauthorized());
        JsonNode body = read(forAi(a.id(), "Bearer " + TOKEN)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profile_version").value(1))
                .andExpect(jsonPath("$.generated_at").isString())
                .andExpect(jsonPath("$.explicit_profile.domains[0]").value("software_development"))
                .andExpect(jsonPath("$.explicit_profile.domains[1]").value("gaming"))
                .andExpect(jsonPath("$.explicit_profile.preferred_brands[0]").value(brand(0)))
                .andExpect(
                        jsonPath("$.explicit_profile.preferred_categories[0]").value(category(0)))
                .andExpect(jsonPath("$.explicit_profile.budget_band.code").value("over_50m"))
                .andExpect(jsonPath("$.explicit_profile.budget_band.min_vnd").value(50_000_000))
                .andReturn());
        assertThat(body.get("explicit_profile")
                        .get("budget_band")
                        .get("max_vnd")
                        .isNull())
                .isTrue();
        assertThat(body.toString()).doesNotContain("label", "email", a.email());

        // Chưa có hồ sơ: 200 với giá trị rỗng để AI chạy như chưa cá nhân hóa.
        forAi(UUID.randomUUID().toString(), "Bearer " + TOKEN)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profile_version").value(0))
                .andExpect(jsonPath("$.explicit_profile.domains.length()").value(0))
                .andExpect(jsonPath("$.explicit_profile.budget_band").isEmpty());
        forAi("not-a-uuid", "Bearer " + TOKEN).andExpect(status().isBadRequest());
    }
}
