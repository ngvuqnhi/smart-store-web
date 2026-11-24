package vn.nhom05.smartstore.user.service;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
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
import org.springframework.transaction.annotation.Transactional;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.user.dto.Account;
import vn.nhom05.smartstore.user.dto.ProfileRequest;
import vn.nhom05.smartstore.user.dto.RegisterRequest;
import vn.nhom05.smartstore.user.dto.UserSummary;
import vn.nhom05.smartstore.user.repository.UserRepository;

/** Đăng ký, đăng nhập, hồ sơ cá nhân và tài khoản đang đăng nhập. */
@Service
public class AccountService implements UserDetailsService {
    private static final Set<String> ROLES = Set.of("CUSTOMER", "ADMIN");
    private static final Set<String> STATUSES = Set.of("ACTIVE", "LOCKED");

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

    /**
     * Tạo tài khoản nếu chưa có, hoặc đưa tài khoản đã có về đúng vai trò, trạng thái ACTIVE và mật khẩu cho trước. Dùng
     * cho tài khoản thử cố định; chỉ ghi khi có khác biệt.
     */
    @Transactional
    public void ensureAccount(String email, String fullName, String password, String role) {
        var existing = users.findCredentials(email);
        if (existing.isEmpty()) {
            users.insertIfAbsent(email, fullName, encoder.encode(password), role);
            return;
        }
        var account = existing.get();
        if (!role.equals(account.role()) || !"ACTIVE".equals(account.status()))
            users.updateAccess(account.id(), role, "ACTIVE");
        if (!encoder.matches(password, account.passwordHash()))
            users.updatePasswordHash(account.id(), encoder.encode(password));
    }

    /** Tài khoản mới tạo gần đây nhất trước (trang quản trị). */
    public List<UserSummary> recent(int limit) {
        return users.findRecent(limit);
    }

    /** Đổi vai trò/trạng thái. Không cho tự khóa hoặc tự hạ quyền, và luôn còn ít nhất một admin hoạt động. */
    @Transactional
    public Account changeAccess(UUID actorId, UUID targetId, String role, String status) {
        if (!ROLES.contains(role) || !STATUSES.contains(status))
            throw ApiException.invalid("Vai trò hoặc trạng thái không hợp lệ.");
        users.lockForAccessChange();
        users.findById(targetId).orElseThrow(ApiException::missing);
        if (actorId.equals(targetId) && (!role.equals("ADMIN") || !status.equals("ACTIVE")))
            throw ApiException.conflict("Không tự khóa hoặc hạ quyền tài khoản quản trị đang dùng.");
        users.updateAccess(targetId, role, status);
        if (users.countActiveAdmins() == 0) throw ApiException.conflict("Cần ít nhất một quản trị viên hoạt động.");
        return byId(targetId);
    }

    public Account updateProfile(UUID id, ProfileRequest request) {
        users.updateProfile(id, request.fullName(), request.trackingOptOut());
        return byId(id);
    }
}
