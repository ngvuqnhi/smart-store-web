package vn.nhom05.smartstore.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Quên mật khẩu: identifier là email hoặc số điện thoại đã xác thực. Bước gửi mã chỉ cần identifier; bước đặt lại cần
 * thêm mã và mật khẩu mới nhập hai lần.
 */
public record PasswordResetRequest(
        @NotBlank @Size(max = 160) String identifier,
        @Pattern(regexp = "\\d{6}") String code,
        @Size(min = 8, max = 72) String newPassword,
        @Size(max = 72) String confirmPassword) {}
