package vn.nhom05.smartstore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Đăng ký có xác thực email hoặc số điện thoại (người dùng chọn) bằng mã 6 chữ số, quên mật khẩu, đổi số điện thoại. Email/SMS đang giả lập;
 * profile test bật app.verification.reveal-code nên API trả kèm mã (revealedCode).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AccountVerificationTest {
    static final String PASSWORD = "StrongPass123!";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcTemplate db;

    record Pending(String email, String phone, MockHttpSession session) {}

    static String phone() {
        return String.format("09%08d", ThreadLocalRandom.current().nextInt(100_000_000));
    }

    ResultActions send(MockHttpServletRequestBuilder request, MockHttpSession session, Object body) throws Exception {
        return mvc.perform(request.session(session)
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }

    JsonNode read(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    /** Đăng ký mới: phiên trả về đang giữ tài khoản chờ xác thực. */
    Pending register() throws Exception {
        String email = "xt-" + UUID.randomUUID() + "@example.test";
        String phone = phone();
        var result = send(
                        post("/api/v1/auth/register"),
                        new MockHttpSession(),
                        Map.of("email", email, "phone", phone, "password", PASSWORD, "fullName", "Xác thực"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.phone").value(phone))
                .andExpect(jsonPath("$.emailVerified").value(false))
                .andExpect(jsonPath("$.phoneVerified").value(false));
        return new Pending(
                email, phone, (MockHttpSession) result.andReturn().getRequest().getSession());
    }

    String code(MockHttpSession session, String channel) throws Exception {
        return read(send(post("/api/v1/auth/verification/send"), session, Map.of("channel", channel))
                        .andExpect(status().isOk()))
                .get("revealedCode")
                .asText();
    }

    ResultActions confirm(MockHttpSession session, String channel, String code) throws Exception {
        return send(post("/api/v1/auth/verification/confirm"), session, Map.of("channel", channel, "code", code));
    }

    ResultActions login(String identifier, String password) throws Exception {
        return mvc.perform(post("/api/v1/auth/login")
                .session(new MockHttpSession())
                .with(csrf())
                .param("email", identifier)
                .param("password", password));
    }

    static String wrong(String code) {
        return code.equals("000000") ? "111111" : "000000";
    }

    @Test
    void registrationNeedsAValidUniquePhone() throws Exception {
        var session = new MockHttpSession();
        String email = "xt-" + UUID.randomUUID() + "@example.test";
        send(post("/api/v1/auth/register"), session, Map.of("email", email, "password", PASSWORD))
                .andExpect(status().isBadRequest());
        send(post("/api/v1/auth/register"), session, Map.of("email", email, "phone", "12345", "password", PASSWORD))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("Số điện thoại không hợp lệ")));
        Pending a = register();
        // Cùng số điện thoại viết kiểu khác (+84, khoảng trắng) vẫn là trùng.
        String sameNumber = "+84 " + a.phone().substring(1, 4) + " " + a.phone().substring(4);
        send(post("/api/v1/auth/register"), session, Map.of("email", email, "phone", sameNumber, "password", PASSWORD))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("Số điện thoại này đã được dùng")));
    }

    @Test
    void newAccountVerifiesEmailOrPhoneOfItsChoiceThenIsSignedIn() throws Exception {
        Pending a = register();
        mvc.perform(get("/api/v1/auth/verification").session(a.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(containsString("***@example.test")))
                .andExpect(jsonPath("$.phone")
                        .value(a.phone().substring(0, 3) + "****" + a.phone().substring(7)))
                .andExpect(jsonPath("$.verified").value(false));
        // Mật khẩu đúng nhưng chưa xác thực: không đăng nhập được, được chuyển sang bước nhập mã.
        var blocked = login(a.email(), PASSWORD)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.verificationRequired").value(true));
        // Mật khẩu sai thì không lộ là tài khoản chưa xác thực.
        login(a.email(), "SaiMatKhau1").andExpect(status().isUnauthorized());
        var session = (MockHttpSession) blocked.andReturn().getRequest().getSession();
        mvc.perform(get("/api/v1/me").session(session)).andExpect(status().isUnauthorized());

        // Người dùng chọn nhận mã qua SMS; chỉ cần một kênh.
        String smsCode = code(session, "SMS");
        assertThat(smsCode).matches("\\d{6}");
        // Gửi lại ngay thì phải chờ.
        send(post("/api/v1/auth/verification/send"), session, Map.of("channel", "SMS"))
                .andExpect(status().isTooManyRequests());
        confirm(session, "SMS", wrong(smsCode))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("Còn 4 lần thử")));
        confirm(session, "SMS", smsCode)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status.phoneVerified").value(true))
                .andExpect(jsonPath("$.status.emailVerified").value(false))
                .andExpect(jsonPath("$.status.verified").value(true))
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.role").value("CUSTOMER"));
        // Mã đã dùng không dùng lại được.
        confirm(session, "SMS", smsCode).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.emailVerified").value(false))
                .andExpect(jsonPath("$.phoneVerified").value(true));
        // Mã chỉ lưu bản băm.
        assertThat(db.queryForList(
                        "SELECT code_hash FROM app.verification_codes WHERE target=?", String.class, a.phone()))
                .allMatch(hash -> hash.startsWith("$2"));
        // Đăng nhập được bằng email hoặc số điện thoại (viết kiểu nào cũng được).
        login(a.email(), PASSWORD).andExpect(status().isOk());
        login("+84" + a.phone().substring(1), PASSWORD).andExpect(status().isOk());
        // Email chưa xác thực thì không nhận mã quên mật khẩu (vẫn cùng một câu trả lời).
        JsonNode viaEmail = read(send(
                        post("/api/v1/auth/password-reset/request"),
                        new MockHttpSession(),
                        Map.of("identifier", a.email()))
                .andExpect(status().isOk()));
        assertThat(viaEmail.has("revealedCode")).isFalse();

        // Xác thực nốt email ở trang cá nhân.
        String emailCode = read(send(post("/api/v1/me/verification/send"), session, Map.of("channel", "EMAIL"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.channel").value("EMAIL")))
                .get("revealedCode")
                .asText();
        send(post("/api/v1/me/verification/confirm"), session, Map.of("channel", "EMAIL", "code", wrong(emailCode)))
                .andExpect(status().isBadRequest());
        send(post("/api/v1/me/verification/confirm"), session, Map.of("channel", "EMAIL", "code", emailCode))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.emailVerified").value(true))
                .andExpect(jsonPath("$.phoneVerified").value(true));
        send(post("/api/v1/me/verification/send"), session, Map.of("channel", "EMAIL"))
                .andExpect(status().isConflict());
        send(post("/api/v1/me/verification/send"), new MockHttpSession(), Map.of("channel", "EMAIL"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void codeStopsWorkingAfterFiveWrongTriesOrWhenExpired() throws Exception {
        Pending a = register();
        String code = code(a.session(), "EMAIL");
        for (int i = 0; i < 5; i++) confirm(a.session(), "EMAIL", wrong(code)).andExpect(status().isBadRequest());
        confirm(a.session(), "EMAIL", code)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("Hãy gửi lại mã mới")));

        Pending b = register();
        String expired = code(b.session(), "SMS");
        db.update("UPDATE app.verification_codes SET expires_at=now() - interval '1 second' WHERE target=?", b.phone());
        confirm(b.session(), "SMS", expired)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("hết hạn")));
        // Không có phiên chờ xác thực thì không gửi/nhập mã được.
        mvc.perform(get("/api/v1/auth/verification").session(new MockHttpSession()))
                .andExpect(status().isUnauthorized());
    }

    /** Tài khoản đã xác thực cả hai: email khi đăng ký (đăng nhập luôn), số điện thoại ở trang cá nhân. */
    Pending verified() throws Exception {
        Pending a = register();
        confirm(a.session(), "EMAIL", code(a.session(), "EMAIL"))
                .andExpect(jsonPath("$.authenticated").value(true));
        String sms = read(send(post("/api/v1/me/verification/send"), a.session(), Map.of("channel", "SMS")))
                .get("revealedCode")
                .asText();
        send(post("/api/v1/me/verification/confirm"), a.session(), Map.of("channel", "SMS", "code", sms))
                .andExpect(jsonPath("$.phoneVerified").value(true));
        return a;
    }

    @Test
    void forgottenPasswordIsResetWithACodeSentToEmailOrPhone() throws Exception {
        Pending a = verified();
        var anonymous = new MockHttpSession();
        // Không có tài khoản: cùng câu trả lời, không gửi mã nào.
        JsonNode unknown = read(send(
                        post("/api/v1/auth/password-reset/request"),
                        anonymous,
                        Map.of("identifier", "khong-co-" + UUID.randomUUID() + "@example.test"))
                .andExpect(status().isOk()));
        assertThat(unknown.has("revealedCode")).isFalse();
        JsonNode sent =
                read(send(post("/api/v1/auth/password-reset/request"), anonymous, Map.of("identifier", a.phone()))
                        .andExpect(status().isOk()));
        assertThat(sent.get("message").asText())
                .isEqualTo(unknown.get("message").asText());
        String code = sent.get("revealedCode").asText();
        Map<String, String> reset = Map.of(
                "identifier",
                a.phone(),
                "code",
                wrong(code),
                "newPassword",
                "NewPass456!",
                "confirmPassword",
                "NewPass456!");
        send(post("/api/v1/auth/password-reset/confirm"), anonymous, reset).andExpect(status().isBadRequest());
        send(
                        post("/api/v1/auth/password-reset/confirm"),
                        anonymous,
                        Map.of(
                                "identifier",
                                a.phone(),
                                "code",
                                code,
                                "newPassword",
                                "NewPass456!",
                                "confirmPassword",
                                "Khac456!"))
                .andExpect(status().isBadRequest());
        send(
                        post("/api/v1/auth/password-reset/confirm"),
                        anonymous,
                        Map.of(
                                "identifier",
                                a.phone(),
                                "code",
                                code,
                                "newPassword",
                                "NewPass456!",
                                "confirmPassword",
                                "NewPass456!"))
                .andExpect(status().isNoContent());
        login(a.email(), PASSWORD).andExpect(status().isUnauthorized());
        login(a.email(), "NewPass456!").andExpect(status().isOk());

        // Qua email, chờ hết thời gian gửi lại của mục đích này (giả lập bằng cách lùi mốc gửi trước).
        db.update(
                "UPDATE app.verification_codes SET created_at=created_at - interval '2 minutes' WHERE target=?",
                a.phone());
        String emailCode = read(send(
                                post("/api/v1/auth/password-reset/request"), anonymous, Map.of("identifier", a.email()))
                        .andExpect(status().isOk()))
                .get("revealedCode")
                .asText();
        send(
                        post("/api/v1/auth/password-reset/confirm"),
                        anonymous,
                        Map.of(
                                "identifier",
                                a.email(),
                                "code",
                                emailCode,
                                "newPassword",
                                "ThirdPass789!",
                                "confirmPassword",
                                "ThirdPass789!"))
                .andExpect(status().isNoContent());
        login(a.phone(), "ThirdPass789!").andExpect(status().isOk());
    }

    @Test
    void phoneIsChangedOnlyAfterTheSmsCode() throws Exception {
        Pending a = verified();
        Pending other = verified();
        MockHttpSession session = a.session();
        send(put("/api/v1/me/phone"), session, Map.of("phone", other.phone(), "currentPassword", PASSWORD))
                .andExpect(status().isConflict());
        send(put("/api/v1/me/phone"), session, Map.of("phone", phone(), "currentPassword", "sai-mat-khau"))
                .andExpect(status().isBadRequest());
        String newPhone = phone();
        String code = read(send(
                                put("/api/v1/me/phone"),
                                session,
                                Map.of("phone", newPhone, "currentPassword", PASSWORD))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.channel").value("SMS")))
                .get("revealedCode")
                .asText();
        mvc.perform(get("/api/v1/me").session(session))
                .andExpect(jsonPath("$.phone").value(a.phone()));
        send(post("/api/v1/me/phone/confirm"), session, Map.of("code", code))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").value(newPhone))
                .andExpect(jsonPath("$.phoneVerified").value(true));
        login(newPhone, PASSWORD).andExpect(status().isOk());
        login(a.phone(), PASSWORD).andExpect(status().isUnauthorized());
    }

    @Test
    void emailPhonePasswordAreChangedOnTheirOwnPages() throws Exception {
        MockHttpSession session = verified().session();
        // Trang cá nhân chỉ có nút sang trang riêng, không có sẵn form đổi.
        mvc.perform(get("/profile").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"/profile/email\"")))
                .andExpect(content().string(containsString("href=\"/profile/password\"")))
                .andExpect(content().string(not(containsString("id=\"email-form\""))))
                .andExpect(content().string(not(containsString("id=\"password-form\""))));
        Map<String, String> pages = Map.of(
                "/profile/email", "id=\"email-form\"",
                "/profile/phone", "id=\"phone-form\"",
                "/profile/password", "id=\"password-form\"",
                "/profile/verify", "id=\"contact-verify-form\"");
        for (var page : pages.entrySet())
            mvc.perform(get(page.getKey()).session(session))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString(page.getValue())))
                    .andExpect(content().string(containsString("href=\"/profile\"")));
        mvc.perform(get("/profile/khac").session(session)).andExpect(status().isNotFound());
    }
}
