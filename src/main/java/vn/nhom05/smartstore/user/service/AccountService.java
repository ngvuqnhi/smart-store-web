package vn.nhom05.smartstore.user.service;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.user.dto.Account;
import vn.nhom05.smartstore.user.dto.ProfileRequest;
import vn.nhom05.smartstore.user.dto.RegisterRequest;
import vn.nhom05.smartstore.user.repository.UserRepository;

/** Đăng ký, đăng nhập, hồ sơ cá nhân và tài khoản đang đăng nhập. */
@Service
public class AccountService implements UserDetailsService {
    private final UserRepository users;
    private final PasswordEncoder encoder;

    public AccountService(UserRepository users, PasswordEncoder encoder) {
        this.users = users;
        this.encoder = encoder;
    }

    public Optional<Account> find(UUID id) {
        return users.findById(id);
    }

    public Account byId(UUID id) {
        return users.findById(id).orElseThrow(ApiException::missing);
    }

    /** ID tài khoản đang đăng nhập; chưa đăng nhập thì báo 401. */
    public UUID currentId() {
        UUID id = optionalId();
        if (id == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "Bạn cần đăng nhập.");
        return id;
    }

    /** ID tài khoản đang đăng nhập, hoặc null với khách. */
    public UUID optionalId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) return null;
        return UUID.fromString(auth.getName());
    }

    @Override
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        return users.findCredentials(email.trim())
                .map(c -> User.withUsername(c.id().toString())
                        .password(c.passwordHash())
                        .roles(c.role())
                        .disabled(!"ACTIVE".equals(c.status()))
                        .build())
                .orElseThrow(() -> new UsernameNotFoundException("Invalid account"));
    }

    public Account register(RegisterRequest request) {
        // BCrypt chỉ dùng 72 byte đầu; chặn trước để hai mật khẩu dài khác nhau không trùng băm.
        if (request.password().getBytes(StandardCharsets.UTF_8).length > 72)
            throw ApiException.invalid("Mật khẩu tối đa 72 byte UTF-8.");
        UUID id = UUID.randomUUID();
        users.insert(
                id,
                request.email().trim().toLowerCase(Locale.ROOT),
                request.fullName(),
                encoder.encode(request.password()));
        return byId(id);
    }

    public Account updateProfile(UUID id, ProfileRequest request) {
        users.updateProfile(id, request.fullName(), request.trackingOptOut());
        return byId(id);
    }
}
