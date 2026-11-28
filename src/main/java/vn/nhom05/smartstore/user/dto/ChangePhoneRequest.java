package vn.nhom05.smartstore.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Thêm hoặc đổi số điện thoại: phải nhập đúng mật khẩu hiện tại; số mới chỉ được lưu sau khi xác nhận mã SMS. */
public record ChangePhoneRequest(
        @NotBlank @Size(max = 20) String phone, @NotBlank @Size(max = 72) String currentPassword) {}
