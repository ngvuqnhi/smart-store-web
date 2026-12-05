package vn.nhom05.smartstore.admin.dto;

import jakarta.validation.constraints.NotBlank;

public record AccessRequest(@NotBlank String role, @NotBlank String status) {}
