package vn.nhom05.smartstore.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record VerificationRequest(
        @NotBlank @Pattern(regexp = "EMAIL|SMS") String channel, @Pattern(regexp = "\\d{6}") String code) {}
