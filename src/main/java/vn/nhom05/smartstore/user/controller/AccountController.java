package vn.nhom05.smartstore.user.controller;

import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.nhom05.smartstore.user.dto.Account;
import vn.nhom05.smartstore.user.dto.ProfileRequest;
import vn.nhom05.smartstore.user.dto.RegisterRequest;
import vn.nhom05.smartstore.user.service.AccountService;

/** Đăng ký và hồ sơ cá nhân. Đăng nhập/đăng xuất do Spring Security xử lý (SecurityConfig). */
@RestController
@RequestMapping("/api/v1")
public class AccountController {
    private final AccountService accounts;

    public AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    @GetMapping("/auth/csrf")
    public Map<String, String> csrf(CsrfToken token) {
        return Map.of("headerName", token.getHeaderName(), "token", token.getToken());
    }

    @PostMapping("/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    public Account register(@Valid @RequestBody RegisterRequest body) {
        return accounts.register(body);
    }

    @GetMapping("/me")
    public Account me() {
        return accounts.byId(accounts.currentId());
    }

    @PatchMapping("/me")
    public Account updateProfile(@Valid @RequestBody ProfileRequest body) {
        return accounts.updateProfile(accounts.currentId(), body);
    }
}
