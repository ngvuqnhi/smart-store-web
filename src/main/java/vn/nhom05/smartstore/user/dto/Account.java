package vn.nhom05.smartstore.user.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;

/**
 * Thông tin tài khoản trả cho giao diện; không bao giờ chứa mật khẩu. phone null với tài khoản tạo trước khi có số điện
 * thoại (thêm sau ở trang cá nhân). explicitProfileCompleted: đã làm khảo sát sở thích chưa; chỉ GET /me điền, các
 * response khác để null (không có trong JSON).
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
        boolean phoneVerified,
        @JsonInclude(JsonInclude.Include.NON_NULL) Boolean explicitProfileCompleted) {
    public Account withExplicitProfileCompleted(boolean completed) {
        return new Account(
                id, email, fullName, role, status, trackingOptOut, phone, emailVerified, phoneVerified, completed);
    }
}
