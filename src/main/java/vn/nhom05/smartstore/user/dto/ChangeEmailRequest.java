package vn.nhom05.smartstore.user.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ChangeEmailRequest(
        @NotBlank @Email @Size(max = 160) String email, @NotBlank @Size(max = 72) String currentPassword) {}
