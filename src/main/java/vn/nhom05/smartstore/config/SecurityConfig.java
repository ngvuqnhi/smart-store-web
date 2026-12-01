package vn.nhom05.smartstore.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AccountStatusException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.web.filter.OncePerRequestFilter;
import vn.nhom05.smartstore.preference.service.ExplicitProfileService;
import vn.nhom05.smartstore.user.dto.Account;
import vn.nhom05.smartstore.user.dto.AccountUser;
import vn.nhom05.smartstore.user.service.AccountService;

@Configuration
public class SecurityConfig {
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /** Mật khẩu đúng nhưng email hoặc số điện thoại chưa xác thực: chưa cho đăng nhập, chuyển sang bước nhập mã. */
    static final class UnverifiedAccountException extends AccountStatusException {
        private final UUID userId;

        UnverifiedAccountException(UUID userId) {
            super("Account not verified");
            this.userId = userId;
        }
    }

    /**
     * Đăng nhập bằng email hoặc số điện thoại. Tài khoản chưa xác thực chỉ bị chặn sau khi mật khẩu đúng, để không lộ email
     * nào đã đăng ký.
     */
    @Bean
    DaoAuthenticationProvider authenticationProvider(AccountService accounts, PasswordEncoder encoder) {
        var provider = new DaoAuthenticationProvider(accounts);
        provider.setPasswordEncoder(encoder);
        provider.setPostAuthenticationChecks(user -> {
            if (user instanceof AccountUser account && !account.verified())
                throw new UnverifiedAccountException(account.id());
        });
        return provider;
    }

    private static final List<String> STATIC_PREFIXES = List.of("/css/", "/js/", "/images/", "/favicon");

    static boolean isStaticResource(HttpServletRequest req) {
        String path = req.getRequestURI().substring(req.getContextPath().length());
        return STATIC_PREFIXES.stream().anyMatch(path::startsWith);
    }

    static boolean isAdmin(Authentication auth) {
        return auth != null && auth.getAuthorities().stream().anyMatch(g -> "ROLE_ADMIN".equals(g.getAuthority()));
    }

    @Bean
    SecurityFilterChain chain(HttpSecurity http, AccountService accounts, ExplicitProfileService profiles)
            throws Exception {
        // Khách chưa đăng nhập và khách hàng được dùng; tài khoản quản trị thì không.
        AuthorizationManager<RequestAuthorizationContext> notAdmin =
                (auth, context) -> new AuthorizationDecision(!isAdmin(auth.get()));
        http.authorizeHttpRequests(a -> a.requestMatchers("/api/v1/admin/**", "/admin/**")
                .hasRole("ADMIN")
                // Chức năng mua sắm dành cho khách hàng; admin chỉ xem cửa hàng để kiểm tra catalog.
                .requestMatchers(
                        "/api/v1/cart/**", "/api/v1/conversations/**", "/api/v1/favorites/**", "/cart", "/favorites")
                .hasRole("CUSTOMER")
                .requestMatchers(HttpMethod.GET, "/api/v1/recommendations/**")
                .hasRole("CUSTOMER")
                .requestMatchers(HttpMethod.POST, "/api/v1/recommendations")
                .access(notAdmin)
                // Khảo sát sở thích dành cho khách hàng (admin không mua sắm nên không có hồ sơ sở thích).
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
                        // Máy chủ AI đọc hồ sơ sở thích: không có phiên, service kiểm tra token dịch vụ.
                        "/api/v1/internal/subjects/*/explicit-profile")
                .permitAll()
                .requestMatchers("/api/**")
                .denyAll()
                // Trang HTML và tài nguyên tĩnh xem công khai (trang riêng tư đã khai báo ở trên). Đường dẫn lạ trả
                // trang 404 thay vì bị chuyển tới trang đăng nhập.
                .requestMatchers(HttpMethod.GET, "/**")
                .permitAll()
                .requestMatchers("/error")
                .permitAll()
                .anyRequest()
                .denyAll());
        http.formLogin(f -> f.loginPage("/login")
                .loginProcessingUrl("/api/v1/auth/login")
                .usernameParameter("email")
                .successHandler((req, res, auth) -> {
                    res.setCharacterEncoding("UTF-8");
                    res.setContentType("application/json");
                    // Trả vai trò để giao diện chuyển admin tới /admin, khách hàng tới /profile; khách hàng chưa làm
                    // khảo sát sở thích thì tới /onboarding.
                    boolean admin = isAdmin(auth);
                    boolean completed = admin || profiles.completed(UUID.fromString(auth.getName()));
                    res.getWriter()
                            .write("{\"authenticated\":true,\"role\":\"" + (admin ? "ADMIN" : "CUSTOMER")
                                    + "\",\"explicitProfileCompleted\":" + completed + "}");
                })
                .failureHandler((req, res, e) -> {
                    res.setCharacterEncoding("UTF-8");
                    res.setContentType("application/json");
                    if (e instanceof UnverifiedAccountException unverified) {
                        // Giữ tài khoản trong phiên (chưa đăng nhập) để trang /verify gửi và kiểm tra mã.
                        req.getSession().setAttribute(AccountService.PENDING_VERIFICATION, unverified.userId);
                        res.setStatus(403);
                        res.getWriter()
                                .write("{\"message\":\"Tài khoản chưa xác thực. Hãy xác thực email hoặc số điện thoại"
                                        + " để tiếp tục.\",\"verificationRequired\":true}");
                        return;
                    }
                    res.setStatus(401);
                    res.getWriter()
                            .write("{\"message\":\"Email/số điện thoại hoặc mật khẩu không đúng, hoặc tài khoản đã"
                                    + " khóa.\"}");
                })
                .permitAll());
        http.logout(l -> l.logoutUrl("/api/v1/auth/logout")
                .logoutSuccessHandler((req, res, a) -> res.setStatus(204))
                .invalidateHttpSession(true)
                .deleteCookies("JSESSIONID"));
        http.exceptionHandling(e -> e.authenticationEntryPoint((req, res, ex) -> {
                    if (req.getRequestURI().startsWith(req.getContextPath() + "/api/")) {
                        res.setStatus(401);
                        res.setCharacterEncoding("UTF-8");
                        res.setContentType("application/json");
                        res.getWriter().write("{\"message\":\"Bạn cần đăng nhập.\"}");
                    } else res.sendRedirect(req.getContextPath() + "/login");
                })
                .accessDeniedHandler((req, res, ex) -> {
                    // Lỗi CSRF và trang HTML giữ cách xử lý mặc định (trang lỗi 403).
                    if (ex instanceof CsrfException
                            || !req.getRequestURI().startsWith(req.getContextPath() + "/api/")) {
                        res.sendError(403);
                        return;
                    }
                    res.setStatus(403);
                    res.setCharacterEncoding("UTF-8");
                    res.setContentType("application/json");
                    res.getWriter()
                            .write(
                                    isAdmin(SecurityContextHolder.getContext().getAuthentication())
                                            ? "{\"message\":\"Tài khoản quản trị chỉ dùng để xem cửa hàng; chức năng mua sắm dành cho khách hàng.\"}"
                                            : "{\"message\":\"Bạn không có quyền thực hiện thao tác này.\"}");
                }));
        // Reload status/role on each request, so locking or demotion takes effect in existing sessions.
        http.addFilterAfter(
                new OncePerRequestFilter() {
                    @Override
                    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                            throws ServletException, IOException {
                        var auth = SecurityContextHolder.getContext().getAuthentication();
                        // CSS/JS/ảnh ai cũng xem được: không truy vấn tài khoản (mỗi trang ~10 tệp, database ở xa).
                        if (isStaticResource(req)) {
                            chain.doFilter(req, res);
                            return;
                        }
                        if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)) {
                            Account account = null;
                            try {
                                account = accounts.find(UUID.fromString(auth.getName()))
                                        .orElse(null);
                            } catch (IllegalArgumentException ignored) {
                                // Tên đăng nhập trong phiên không phải UUID: coi như phiên không hợp lệ.
                            }
                            if (account == null || !account.status().equals("ACTIVE")) {
                                SecurityContextHolder.clearContext();
                                if (req.getSession(false) != null)
                                    req.getSession(false).invalidate();
                            } else {
                                SecurityContextHolder.getContext()
                                        .setAuthentication(new UsernamePasswordAuthenticationToken(
                                                account.id().toString(),
                                                null,
                                                List.of(new SimpleGrantedAuthority("ROLE_" + account.role()))));
                            }
                        }
                        chain.doFilter(req, res);
                    }
                },
                SecurityContextHolderFilter.class);
        return http.build();
    }
}
