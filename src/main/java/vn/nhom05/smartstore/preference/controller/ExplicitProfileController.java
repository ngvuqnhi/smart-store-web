package vn.nhom05.smartstore.preference.controller;

import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.nhom05.smartstore.preference.dto.AiExplicitProfile;
import vn.nhom05.smartstore.preference.dto.ExplicitProfileOptions;
import vn.nhom05.smartstore.preference.dto.ExplicitProfileRequest;
import vn.nhom05.smartstore.preference.dto.ExplicitProfileView;
import vn.nhom05.smartstore.preference.service.ExplicitProfileService;
import vn.nhom05.smartstore.user.service.AccountService;

/**
 * Hồ sơ sở thích (khảo sát 4 câu). /me/... dành cho khách hàng đang đăng nhập (mã tài khoản lấy từ phiên, không nhận từ
 * body); /internal/... dành cho máy chủ AI, xác thực bằng token dịch vụ thay vì phiên.
 */
@RestController
@RequestMapping("/api/v1")
public class ExplicitProfileController {
    private final ExplicitProfileService profiles;
    private final AccountService accounts;

    public ExplicitProfileController(ExplicitProfileService profiles, AccountService accounts) {
        this.profiles = profiles;
        this.accounts = accounts;
    }

    @GetMapping("/me/explicit-profile/options")
    public ExplicitProfileOptions options() {
        return profiles.options();
    }

    @GetMapping("/me/explicit-profile")
    public ExplicitProfileView get() {
        return profiles.view(accounts.currentId());
    }

    @PutMapping("/me/explicit-profile")
    public ExplicitProfileView put(@Valid @RequestBody ExplicitProfileRequest body) {
        return profiles.save(accounts.currentId(), body);
    }

    @GetMapping("/internal/subjects/{subjectId}/explicit-profile")
    public AiExplicitProfile forAi(
            @PathVariable String subjectId,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        return profiles.forAi(authorization, subjectId);
    }
}
