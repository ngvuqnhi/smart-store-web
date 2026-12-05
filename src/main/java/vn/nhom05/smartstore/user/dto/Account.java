package vn.nhom05.smartstore.user.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;

public record Account(
        UUID id,
        String email,
        String fullName,
        String role,
        String status,
        boolean trackingOptOut,
        String phone,
        boolean emailVerified,
        boolean phoneVerified,
        @JsonInclude(JsonInclude.Include.NON_NULL) Boolean explicitProfileCompleted) {
    public Account withExplicitProfileCompleted(boolean completed) {
        return new Account(
                id, email, fullName, role, status, trackingOptOut, phone, emailVerified, phoneVerified, completed);
    }
}
