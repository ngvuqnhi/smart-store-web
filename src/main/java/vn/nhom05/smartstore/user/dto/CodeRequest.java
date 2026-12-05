package vn.nhom05.smartstore.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record CodeRequest(@NotBlank @Pattern(regexp = "\\d{6}") String code) {}
