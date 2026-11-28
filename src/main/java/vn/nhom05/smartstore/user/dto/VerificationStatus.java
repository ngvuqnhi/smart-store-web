package vn.nhom05.smartstore.user.dto;

/** Trạng thái xác thực của tài khoản đang chờ xác thực; email/phone đã che bớt. verified: đủ để đăng nhập. */
public record VerificationStatus(
        String email, String phone, boolean emailVerified, boolean phoneVerified, boolean verified) {}
