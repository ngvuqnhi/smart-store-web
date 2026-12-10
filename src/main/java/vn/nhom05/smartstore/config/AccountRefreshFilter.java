package vn.nhom05.smartstore.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import vn.nhom05.smartstore.user.dto.Account;
import vn.nhom05.smartstore.user.service.AccountService;

/**
 * Đọc lại vai trò và trạng thái tài khoản ở mỗi request để khóa hoặc hạ quyền có hiệu lực ngay, không đợi đăng nhập
 * lại. Tài khoản bị khóa hoặc đã xóa thì phiên bị hủy.
 */
final class AccountRefreshFilter extends OncePerRequestFilter {
    private static final List<String> STATIC_PREFIXES = List.of("/css/", "/js/", "/images/", "/favicon");

    private final AccountService accounts;

    AccountRefreshFilter(AccountService accounts) {
        this.accounts = accounts;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        String path = req.getRequestURI().substring(req.getContextPath().length());
        return STATIC_PREFIXES.stream().anyMatch(path::startsWith);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)) {
            Account account = current(auth.getName());
            if (account == null || !account.status().equals("ACTIVE")) {
                SecurityContextHolder.clearContext();
                if (req.getSession(false) != null) req.getSession(false).invalidate();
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

    private Account current(String userId) {
        try {
            return accounts.find(UUID.fromString(userId)).orElse(null);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
