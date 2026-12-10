package vn.nhom05.smartstore.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AccountStatusException;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.CsrfException;
import vn.nhom05.smartstore.preference.service.ExplicitProfileService;
import vn.nhom05.smartstore.user.dto.AccountUser;
import vn.nhom05.smartstore.user.service.AccountService;

@Configuration
public class SecurityConfig {
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    static final class UnverifiedAccountException extends AccountStatusException {
        private final UUID userId;

        UnverifiedAccountException(UUID userId) {
            super("Account not verified");
            this.userId = userId;
        }
    }

    @Bean
    DaoAuthenticationProvider authenticationProvider(AccountService accounts, PasswordEncoder encoder) {
        var provider = new DaoAuthenticationProvider(accounts);
        provider.setPasswordEncoder(encoder);
        // Chỉ kiểm tra sau khi mật khẩu đúng để không lộ tài khoản nào đã đăng ký.
        provider.setPostAuthenticationChecks(user -> {
            if (user instanceof AccountUser account && !account.verified())
                throw new UnverifiedAccountException(account.id());
        });
        return provider;
    }

    static boolean isAdmin(Authentication auth) {
        return auth != null && auth.getAuthorities().stream().anyMatch(g -> "ROLE_ADMIN".equals(g.getAuthority()));
    }

    @Bean
    SecurityFilterChain chain(HttpSecurity http, AccountService accounts, ExplicitProfileService profiles)
            throws Exception {
        authorize(http);
        login(http, profiles);
        http.logout(l -> l.logoutUrl("/api/v1/auth/logout")
                .logoutSuccessHandler((req, res, a) -> res.setStatus(204))
                .invalidateHttpSession(true)
                .deleteCookies("JSESSIONID"));
        errors(http);
        http.addFilterAfter(new AccountRefreshFilter(accounts), SecurityContextHolderFilter.class);
        return http.build();
    }

    /**
     * Quyền theo đường dẫn: quản trị riêng cho ADMIN; giỏ, hội thoại, yêu thích, khảo sát cho khách hàng; API khác
     * phải được liệt kê rõ, còn lại chặn.
     */
    private static void authorize(HttpSecurity http) throws Exception {
        AuthorizationManager<RequestAuthorizationContext> notAdmin =
                (auth, context) -> new AuthorizationDecision(!isAdmin(auth.get()));
        http.authorizeHttpRequests(a -> a.requestMatchers("/api/v1/admin/**", "/admin/**")
                .hasRole("ADMIN")
                .requestMatchers(
                        "/api/v1/cart/**", "/api/v1/conversations/**", "/api/v1/favorites/**", "/cart", "/favorites")
                .hasRole("CUSTOMER")
                .requestMatchers(HttpMethod.GET, "/api/v1/recommendations/**")
                .hasRole("CUSTOMER")
                .requestMatchers(HttpMethod.POST, "/api/v1/recommendations")
                .access(notAdmin)
                .requestMatchers(
                        "/api/v1/me/explicit-profile",
                        "/api/v1/me/explicit-profile/**",
                        "/onboarding",
                        "/profile/preferences")
                .hasRole("CUSTOMER")
                .requestMatchers("/api/v1/me/**", "/profile", "/profile/**")
                .authenticated()
                .requestMatchers(
                        HttpMethod.POST,
                        "/api/v1/auth/register",
                        "/api/v1/auth/verification/send",
                        "/api/v1/auth/verification/confirm",
                        "/api/v1/auth/password-reset/request",
                        "/api/v1/auth/password-reset/confirm",
                        "/api/v1/events")
                .permitAll()
                .requestMatchers(
                        HttpMethod.GET,
                        "/api/v1/auth/csrf",
                        "/api/v1/auth/verification",
                        "/api/v1/categories",
                        "/api/v1/suppliers/**",
                        "/api/v1/products/**",
                        "/api/v1/offers/**",
                        "/api/v1/internal/subjects/*/explicit-profile")
                .permitAll()
                .requestMatchers("/api/**")
                .denyAll()
                .requestMatchers(HttpMethod.GET, "/**")
                .permitAll()
                .requestMatchers("/error")
                .permitAll()
                .anyRequest()
                .denyAll());
    }

    /** Đăng nhập bằng form, trả JSON cho JS: vai trò và đã làm khảo sát chưa; chưa xác thực thì chuyển sang nhập mã. */
    private static void login(HttpSecurity http, ExplicitProfileService profiles) throws Exception {
        http.formLogin(f -> f.loginPage("/login")
                .loginProcessingUrl("/api/v1/auth/login")
                .usernameParameter("email")
                .successHandler((req, res, auth) -> {
                    boolean admin = isAdmin(auth);
                    boolean completed = admin || profiles.completed(UUID.fromString(auth.getName()));
                    json(
                            res,
                            200,
                            "{\"authenticated\":true,\"role\":\"" + (admin ? "ADMIN" : "CUSTOMER")
                                    + "\",\"explicitProfileCompleted\":" + completed + "}");
                })
                .failureHandler((req, res, e) -> {
                    if (e instanceof UnverifiedAccountException unverified) {
                        req.getSession().setAttribute(AccountService.PENDING_VERIFICATION, unverified.userId);
                        json(
                                res,
                                403,
                                "{\"message\":\"Tài khoản chưa xác thực. Hãy xác thực email hoặc số điện thoại"
                                        + " để tiếp tục.\",\"verificationRequired\":true}");
                        return;
                    }
                    json(
                            res,
                            401,
                            "{\"message\":\"Email/số điện thoại hoặc mật khẩu không đúng, hoặc tài khoản đã khóa.\"}");
                })
                .permitAll());
    }

    /** Chưa đăng nhập: API trả 401 JSON, trang thì chuyển tới đăng nhập kèm trang đang xem. Không đủ quyền: 403. */
    private static void errors(HttpSecurity http) throws Exception {
        http.exceptionHandling(e -> e.authenticationEntryPoint((req, res, ex) -> {
                    if (isApi(req)) {
                        json(res, 401, "{\"message\":\"Bạn cần đăng nhập.\"}");
                        return;
                    }
                    String target =
                            req.getRequestURI() + (req.getQueryString() == null ? "" : "?" + req.getQueryString());
                    res.sendRedirect(
                            req.getContextPath() + "/login?next=" + URLEncoder.encode(target, StandardCharsets.UTF_8));
                })
                .accessDeniedHandler((req, res, ex) -> {
                    if (ex instanceof CsrfException || !isApi(req)) {
                        res.sendError(403);
                        return;
                    }
                    json(
                            res,
                            403,
                            isAdmin(SecurityContextHolder.getContext().getAuthentication())
                                    ? "{\"message\":\"Tài khoản quản trị chỉ dùng để xem cửa hàng; chức năng mua sắm dành cho khách hàng.\"}"
                                    : "{\"message\":\"Bạn không có quyền thực hiện thao tác này.\"}");
                }));
    }

    private static boolean isApi(HttpServletRequest req) {
        return req.getRequestURI().startsWith(req.getContextPath() + "/api/");
    }

    private static void json(HttpServletResponse res, int status, String body) throws IOException {
        res.setStatus(status);
        res.setCharacterEncoding("UTF-8");
        res.setContentType("application/json");
        res.getWriter().write(body);
    }
}
