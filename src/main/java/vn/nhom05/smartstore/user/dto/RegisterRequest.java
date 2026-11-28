package vn.nhom05.smartstore.user.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Đăng ký: email và số điện thoại đều bắt buộc; phải xác thực một trong hai bằng mã (người dùng chọn) trước khi đăng nhập
 * được.
 */
public record RegisterRequest(
        @NotBlank @Email @Size(max = 160) String email,
        @NotBlank @Size(max = 20) String phone,
        @NotBlank @Size(min = 8, max = 72) String password,
        @Size(max = 160) String fullName) {}
