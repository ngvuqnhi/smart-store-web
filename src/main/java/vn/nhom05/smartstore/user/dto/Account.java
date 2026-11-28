package vn.nhom05.smartstore.user.dto;

import java.util.UUID;

/**
 * Thông tin tài khoản trả cho giao diện; không bao giờ chứa mật khẩu. phone null với tài khoản tạo trước khi có số điện
 * thoại (thêm sau ở trang cá nhân).
 */
public record Account(
        UUID id,
        String email,
        String fullName,
        String role,
        String status,
        boolean trackingOptOut,
        String phone,
        boolean emailVerified,
        boolean phoneVerified) {}
