package vn.nhom05.smartstore.user.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.preference.service.ExplicitProfileService;
import vn.nhom05.smartstore.user.dto.Account;
import vn.nhom05.smartstore.user.dto.ChangeEmailRequest;
import vn.nhom05.smartstore.user.dto.ChangePasswordRequest;
import vn.nhom05.smartstore.user.dto.ChangePhoneRequest;
import vn.nhom05.smartstore.user.dto.CodeRequest;
import vn.nhom05.smartstore.user.dto.CodeSent;
import vn.nhom05.smartstore.user.dto.PasswordResetRequest;
import vn.nhom05.smartstore.user.dto.ProfileRequest;
import vn.nhom05.smartstore.user.dto.RegisterRequest;
import vn.nhom05.smartstore.user.dto.VerificationRequest;
import vn.nhom05.smartstore.user.dto.VerificationStatus;
import vn.nhom05.smartstore.user.service.AccountService;
import vn.nhom05.smartstore.user.service.VerificationService;

@RestController
@RequestMapping("/api/v1")
public class AccountController {
    private final AccountService accounts;
    private final ExplicitProfileService profiles;
    private final SecurityContextRepository contexts = new HttpSessionSecurityContextRepository();

    public AccountController(AccountService accounts, ExplicitProfileService profiles) {
        this.accounts = accounts;
        this.profiles = profiles;
    }

    @GetMapping("/auth/csrf")
    public Map<String, String> csrf(CsrfToken token) {
        return Map.of("headerName", token.getHeaderName(), "token", token.getToken());
    }

    @PostMapping("/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    public Account register(@Valid @RequestBody RegisterRequest body, HttpSession session) {
        Account account = accounts.register(body);
        session.setAttribute(AccountService.PENDING_VERIFICATION, account.id());
        return account;
    }

    @GetMapping("/auth/verification")
    public VerificationStatus verificationStatus(HttpSession session) {
        return accounts.verificationStatus(pending(session));
    }

    @PostMapping("/auth/verification/send")
    public CodeSent sendVerification(@Valid @RequestBody VerificationRequest body, HttpSession session) {
        return accounts.sendVerification(pending(session), body.channel());
    }

    @PostMapping("/auth/verification/confirm")
    public Map<String, Object> confirmVerification(
            @Valid @RequestBody VerificationRequest body, HttpServletRequest request, HttpServletResponse response) {
        UUID id = pending(request.getSession());
        if (body.code() == null) throw ApiException.invalid("Nhập mã xác thực 6 chữ số.");
        VerificationStatus status = accounts.confirmVerification(id, body.channel(), body.code());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", status);
        result.put("authenticated", false);
        if (status.verified()) {
            Account account = accounts.byId(id);
            if (account.status().equals("ACTIVE")) {
                signIn(account, request, response);
                result.put("authenticated", true);
                result.put("role", account.role());
                result.put("explicitProfileCompleted", profiles.completed(id));
            }
        }
        return result;
    }

    @PostMapping("/auth/password-reset/request")
    public Map<String, Object> requestPasswordReset(@Valid @RequestBody PasswordResetRequest body) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put(
                "message",
                "Nếu email hoặc số điện thoại đã đăng ký và xác thực, mã đặt lại mật khẩu đã được gửi. Mã hết hạn sau 10"
                        + " phút.");
        result.put("resendInSeconds", VerificationService.RESEND_AFTER.toSeconds());
        // Cả mã trạng thái và các trường phản hồi giống nhau; mã thử chỉ có khi bật reveal-code.
        accounts.requestPasswordReset(body.identifier()).ifPresent(sent -> {
            if (sent.revealedCode() != null) result.put("revealedCode", sent.revealedCode());
        });
        return result;
    }

    @PostMapping("/auth/password-reset/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@Valid @RequestBody PasswordResetRequest body) {
        accounts.resetPassword(body);
    }

    @GetMapping("/me")
    public Account me() {
        UUID id = accounts.currentId();
        return accounts.byId(id).withExplicitProfileCompleted(profiles.completed(id));
    }

    @PatchMapping("/me")
    public Account updateProfile(@Valid @RequestBody ProfileRequest body) {
        return accounts.updateProfile(accounts.currentId(), body);
    }

    @PutMapping("/me/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@Valid @RequestBody ChangePasswordRequest body) {
        accounts.changePassword(accounts.currentId(), body);
    }

    @PutMapping("/me/email")
    public CodeSent changeEmail(@Valid @RequestBody ChangeEmailRequest body) {
        return accounts.startEmailChange(accounts.currentId(), body);
    }

    @PostMapping("/me/email/confirm")
    public Account confirmEmailChange(@Valid @RequestBody CodeRequest body) {
        return accounts.confirmEmailChange(accounts.currentId(), body.code());
    }

    @PutMapping("/me/phone")
    public CodeSent changePhone(@Valid @RequestBody ChangePhoneRequest body) {
        return accounts.startPhoneChange(accounts.currentId(), body);
    }

    @PostMapping("/me/phone/confirm")
    public Account confirmPhoneChange(@Valid @RequestBody CodeRequest body) {
        return accounts.confirmPhoneChange(accounts.currentId(), body.code());
    }

    @PostMapping("/me/verification/send")
    public CodeSent sendOwnVerification(@Valid @RequestBody VerificationRequest body) {
        return accounts.sendVerification(accounts.currentId(), body.channel());
    }

    @PostMapping("/me/verification/confirm")
    public Account confirmOwnVerification(@Valid @RequestBody VerificationRequest body) {
        if (body.code() == null) throw ApiException.invalid("Nhập mã xác thực 6 chữ số.");
        UUID id = accounts.currentId();
        accounts.confirmVerification(id, body.channel(), body.code());
        return accounts.byId(id);
    }

    private static UUID pending(HttpSession session) {
        if (session.getAttribute(AccountService.PENDING_VERIFICATION) instanceof UUID id) return id;
        throw new ApiException(
                HttpStatus.UNAUTHORIZED, "Phiên xác thực đã hết. Hãy đăng nhập lại để tiếp tục xác thực tài khoản.");
    }

    private void signIn(Account account, HttpServletRequest request, HttpServletResponse response) {
        request.getSession().removeAttribute(AccountService.PENDING_VERIFICATION);
        request.changeSessionId();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                account.id().toString(), null, List.of(new SimpleGrantedAuthority("ROLE_" + account.role()))));
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
    }
}
