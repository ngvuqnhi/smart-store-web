package vn.nhom05.smartstore.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** Kênh cần xác thực: EMAIL hoặc SMS (số điện thoại). code chỉ cần khi xác nhận. */
public record VerificationRequest(
        @NotBlank @Pattern(regexp = "EMAIL|SMS") String channel, @Pattern(regexp = "\\d{6}") String code) {}
