package vn.nhom05.smartstore.admin.dto;

import jakarta.validation.constraints.NotBlank;

/** role: CUSTOMER | ADMIN; status: ACTIVE | LOCKED (kiểm tra ở service). */
public record AccessRequest(@NotBlank String role, @NotBlank String status) {}
