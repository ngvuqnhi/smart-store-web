package vn.nhom05.smartstore.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** Mã xác thực 6 chữ số khách nhận qua email hoặc SMS. */
public record CodeRequest(@NotBlank @Pattern(regexp = "\\d{6}") String code) {}
