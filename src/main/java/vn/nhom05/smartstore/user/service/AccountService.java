package vn.nhom05.smartstore.user.service;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.user.dto.Account;
import vn.nhom05.smartstore.user.dto.AccountUser;
import vn.nhom05.smartstore.user.dto.ChangeEmailRequest;
import vn.nhom05.smartstore.user.dto.ChangePasswordRequest;
import vn.nhom05.smartstore.user.dto.ChangePhoneRequest;
import vn.nhom05.smartstore.user.dto.CodeSent;
import vn.nhom05.smartstore.user.dto.PasswordResetRequest;
import vn.nhom05.smartstore.user.dto.ProfileRequest;
import vn.nhom05.smartstore.user.dto.RegisterRequest;
import vn.nhom05.smartstore.user.dto.UserSummary;
import vn.nhom05.smartstore.user.dto.VerificationStatus;
import vn.nhom05.smartstore.user.repository.UserRepository;

/**
 * Đăng ký (phải xác thực email hoặc số điện thoại bằng mã trước khi đăng nhập được), đăng nhập bằng email hoặc số điện
 * thoại, quên mật khẩu, hồ sơ cá nhân và tài khoản đang đăng nhập.
 */
@Service
public class AccountService implements UserDetailsService {
    /** Thuộc tính phiên giữ mã tài khoản vừa đăng ký hoặc vừa đăng nhập nhưng chưa xác thực (controller đặt và đọc). */
    public static final String PENDING_VERIFICATION = "pendingVerificationUserId";

    private static final Pattern PHONE = Pattern.compile("0[35789]\\d{8}");

    /** Email của hai tài khoản thử cố định (DemoAccounts): không cho đổi, vì mỗi lần khởi động web đưa chúng về như cũ. */
    public static final String DEMO_ADMIN_EMAIL = "admin@example.test";

    public static final String DEMO_CUSTOMER_EMAIL = "customer@example.test";
    private static final Set<String> ROLES = Set.of("CUSTOMER", "ADMIN");
    private static final Set<String> STATUSES = Set.of("ACTIVE", "LOCKED");

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final VerificationService verification;

    public AccountService(UserRepository users, PasswordEncoder encoder, VerificationService verification) {
        this.users = users;
        this.encoder = encoder;
        this.verification = verification;
    }

    /**
     * Số di động Việt Nam về dạng 10 chữ số: bỏ khoảng trắng, dấu chấm, gạch, ngoặc; +84/84 thành 0. Không hợp lệ thì
     * null.
     */
    public static String normalizePhone(String raw) {
        if (raw == null) return null;
        String digits = raw.replaceAll("[\\s.()-]", "");
        if (digits.startsWith("+84")) digits = "0" + digits.substring(3);
        else if (digits.startsWith("84") && digits.length() == 11) digits = "0" + digits.substring(2);
        return PHONE.matcher(digits).matches() ? digits : null;
    }

    private static String phoneOrThrow(String raw) {
        String phone = normalizePhone(raw);
        if (phone == null)
            throw ApiException.invalid("Số điện thoại không hợp lệ. Nhập số di động Việt Nam, ví dụ 0912345678.");
        return phone;
    }

    /** Tài khoản theo email hoặc số điện thoại (đã chuẩn hóa). */
    private Optional<UserRepository.Credentials> credentials(String identifier) {
        String value = identifier == null ? "" : identifier.trim();
        String phone = normalizePhone(value);
        return phone != null ? users.findCredentialsByPhone(phone) : users.findCredentials(value);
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

    /** Đăng nhập bằng email hoặc số điện thoại. Tài khoản chưa xác thực bị chặn sau khi mật khẩu đúng (SecurityConfig). */
    @Override
    public UserDetails loadUserByUsername(String identifier) throws UsernameNotFoundException {
        return credentials(identifier)
                .map(c -> new AccountUser(
                        c.id(),
                        c.passwordHash(),
                        "ACTIVE".equals(c.status()),
                        c.verified(),
                        List.of(new SimpleGrantedAuthority("ROLE_" + c.role()))))
                .orElseThrow(() -> new UsernameNotFoundException("Invalid account"));
    }

    /** Tạo tài khoản chưa xác thực; controller giữ mã tài khoản trong phiên để bước xác thực gửi và kiểm tra mã. */
    public Account register(RegisterRequest request) {
        // BCrypt chỉ dùng 72 byte đầu; chặn trước để hai mật khẩu dài khác nhau không trùng băm.
        if (request.password().getBytes(StandardCharsets.UTF_8).length > 72)
            throw ApiException.invalid("Mật khẩu tối đa 72 byte UTF-8.");
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        String phone = phoneOrThrow(request.phone());
        if (users.emailTaken(email)) throw ApiException.conflict("Email này đã được dùng cho tài khoản khác.");
        if (users.phoneTaken(phone)) throw ApiException.conflict("Số điện thoại này đã được dùng cho tài khoản khác.");
        UUID id = UUID.randomUUID();
        users.insert(id, email, phone, request.fullName(), encoder.encode(request.password()));
        return byId(id);
    }

    public VerificationStatus verificationStatus(UUID id) {
        Account account = byId(id);
        // Xác thực một trong hai (người dùng chọn email hoặc SMS) là đăng nhập được; kênh còn lại xác thực sau ở hồ sơ.
        boolean verified = account.emailVerified() || account.phoneVerified();
        return new VerificationStatus(
                VerificationService.mask(account.email()),
                VerificationService.mask(account.phone()),
                account.emailVerified(),
                account.phoneVerified(),
                verified);
    }

    /**
     * Gửi mã xác thực email (EMAIL) hoặc số điện thoại (SMS) hiện tại của tài khoản: lúc đăng ký/đăng nhập khi chưa xác
     * thực, hoặc ở trang cá nhân để xác thực nốt kênh còn lại.
     */
    public CodeSent sendVerification(UUID id, String channel) {
        Account account = byId(id);
        if (channel.equals("EMAIL")) {
            if (account.emailVerified()) throw ApiException.conflict("Email đã được xác thực.");
            return verification.send(id, VerificationService.Purpose.VERIFY_EMAIL, "EMAIL", account.email());
        }
        if (account.phone() == null) throw ApiException.invalid("Tài khoản chưa có số điện thoại.");
        if (account.phoneVerified()) throw ApiException.conflict("Số điện thoại đã được xác thực.");
        return verification.send(id, VerificationService.Purpose.VERIFY_PHONE, "SMS", account.phone());
    }

    public VerificationStatus confirmVerification(UUID id, String channel, String code) {
        if (channel.equals("EMAIL")) {
            verification.confirm(id, VerificationService.Purpose.VERIFY_EMAIL, code);
            users.markEmailVerified(id);
        } else {
            verification.confirm(id, VerificationService.Purpose.VERIFY_PHONE, code);
            users.markPhoneVerified(id);
        }
        return verificationStatus(id);
    }

    /**
     * Quên mật khẩu: gửi mã tới email hoặc số điện thoại đã xác thực của tài khoản đang hoạt động. Không có tài khoản phù hợp
     * thì không gửi gì; controller luôn trả cùng một câu để không lộ email/số điện thoại nào đã đăng ký.
     */
    public Optional<CodeSent> requestPasswordReset(String identifier) {
        String phone = normalizePhone(identifier.trim());
        Optional<Account> account = credentials(identifier)
                .filter(c -> "ACTIVE".equals(c.status()))
                .map(c -> byId(c.id()))
                .filter(a -> phone != null ? a.phoneVerified() : a.emailVerified());
        return account.map(a -> phone != null
                ? verification.send(a.id(), VerificationService.Purpose.RESET_PASSWORD, "SMS", a.phone())
                : verification.send(a.id(), VerificationService.Purpose.RESET_PASSWORD, "EMAIL", a.email()));
    }

    /** Đặt mật khẩu mới bằng mã đã gửi; mật khẩu mới 8–72 ký tự và nhập lại khớp. */
    public void resetPassword(PasswordResetRequest request) {
        if (request.code() == null || request.newPassword() == null)
            throw ApiException.invalid("Nhập mã xác thực và mật khẩu mới.");
        checkNewPassword(request.newPassword(), request.confirmPassword());
        var account = credentials(request.identifier())
                .orElseThrow(() -> ApiException.invalid("Mã đã hết hạn hoặc chưa được gửi. Hãy gửi lại mã."));
        verification.confirm(account.id(), VerificationService.Purpose.RESET_PASSWORD, request.code());
        users.updatePasswordHash(account.id(), encoder.encode(request.newPassword()));
    }

    private static void checkNewPassword(String password, String confirmation) {
        if (password.length() < 8) throw ApiException.invalid("Mật khẩu mới cần ít nhất 8 ký tự.");
        if (!password.equals(confirmation)) throw ApiException.invalid("Mật khẩu nhập lại chưa khớp.");
        if (password.getBytes(StandardCharsets.UTF_8).length > 72)
            throw ApiException.invalid("Mật khẩu tối đa 72 byte UTF-8.");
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
        users.markEmailVerified(account.id());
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

    /** Đổi mật khẩu sau khi kiểm tra mật khẩu hiện tại; phiên đang dùng vẫn giữ. */
    @Transactional
    public void changePassword(UUID id, ChangePasswordRequest request) {
        checkCurrentPassword(id, request.currentPassword());
        checkNewPassword(request.newPassword(), request.confirmPassword());
        if (request.newPassword().equals(request.currentPassword()))
            throw ApiException.invalid("Mật khẩu mới phải khác mật khẩu hiện tại.");
        users.updatePasswordHash(id, encoder.encode(request.newPassword()));
    }

    /**
     * Bước 1 đổi email: kiểm tra mật khẩu hiện tại, email mới không trùng tài khoản khác (không phân biệt hoa thường), rồi
     * gửi mã tới email mới. Email chỉ đổi khi xác nhận đúng mã ({@link #confirmEmailChange}). Hai tài khoản thử không đổi
     * được email vì mỗi lần khởi động web đưa chúng về như cũ.
     */
    public CodeSent startEmailChange(UUID id, ChangeEmailRequest request) {
        checkCurrentPassword(id, request.currentPassword());
        Account account = byId(id);
        if (Set.of(DEMO_ADMIN_EMAIL, DEMO_CUSTOMER_EMAIL)
                .contains(account.email().toLowerCase(Locale.ROOT)))
            throw ApiException.conflict("Không đổi được email của tài khoản thử.");
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (email.equals(account.email().toLowerCase(Locale.ROOT)))
            throw ApiException.invalid("Email mới trùng email hiện tại.");
        if (users.emailTaken(email)) throw ApiException.conflict("Email này đã được dùng cho tài khoản khác.");
        return verification.send(id, VerificationService.Purpose.CHANGE_EMAIL, "EMAIL", email);
    }

    /** Bước 2 đổi email: mã đúng thì email mới (đã nhận mã) thành email đăng nhập, đã xác thực. */
    public Account confirmEmailChange(UUID id, String code) {
        String email = verification.confirm(id, VerificationService.Purpose.CHANGE_EMAIL, code);
        if (users.emailTaken(email)) throw ApiException.conflict("Email này đã được dùng cho tài khoản khác.");
        users.updateEmail(id, email);
        return byId(id);
    }

    /** Bước 1 thêm/đổi số điện thoại: kiểm tra mật khẩu hiện tại, số mới hợp lệ và chưa ai dùng, rồi gửi mã SMS. */
    public CodeSent startPhoneChange(UUID id, ChangePhoneRequest request) {
        checkCurrentPassword(id, request.currentPassword());
        String phone = phoneOrThrow(request.phone());
        if (phone.equals(byId(id).phone())) throw ApiException.invalid("Số mới trùng số hiện tại.");
        if (users.phoneTaken(phone)) throw ApiException.conflict("Số điện thoại này đã được dùng cho tài khoản khác.");
        return verification.send(id, VerificationService.Purpose.CHANGE_PHONE, "SMS", phone);
    }

    /** Bước 2: mã đúng thì lưu số mới, đã xác thực. */
    public Account confirmPhoneChange(UUID id, String code) {
        String phone = verification.confirm(id, VerificationService.Purpose.CHANGE_PHONE, code);
        if (users.phoneTaken(phone)) throw ApiException.conflict("Số điện thoại này đã được dùng cho tài khoản khác.");
        users.updatePhone(id, phone);
        return byId(id);
    }

    private void checkCurrentPassword(UUID id, String password) {
        if (!encoder.matches(password, users.passwordHash(id)))
            throw ApiException.invalid("Mật khẩu hiện tại không đúng.");
    }
}
