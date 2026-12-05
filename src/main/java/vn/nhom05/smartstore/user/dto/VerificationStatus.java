package vn.nhom05.smartstore.user.dto;

public record VerificationStatus(
        String email, String phone, boolean emailVerified, boolean phoneVerified, boolean verified) {}
