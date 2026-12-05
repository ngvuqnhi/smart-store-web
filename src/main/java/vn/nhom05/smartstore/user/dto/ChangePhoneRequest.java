package vn.nhom05.smartstore.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ChangePhoneRequest(
        @NotBlank @Size(max = 20) String phone, @NotBlank @Size(max = 72) String currentPassword) {}
