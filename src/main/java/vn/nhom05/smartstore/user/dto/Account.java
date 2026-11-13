package vn.nhom05.smartstore.user.dto;

import java.util.UUID;

/** Thông tin tài khoản trả cho giao diện; không bao giờ chứa mật khẩu. */
public record Account(UUID id, String email, String fullName, String role, String status, boolean trackingOptOut) {}
