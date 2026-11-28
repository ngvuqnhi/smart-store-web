package vn.nhom05.smartstore.user.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Đổi email đăng nhập: phải nhập đúng mật khẩu hiện tại; email mới chưa thuộc tài khoản khác. */
public record ChangeEmailRequest(
        @NotBlank @Email @Size(max = 160) String email, @NotBlank @Size(max = 72) String currentPassword) {}
