package vn.nhom05.smartstore.user.provider;

/**
 * Nơi gửi mã xác thực tới người dùng. channel: EMAIL hoặc SMS; target: email hoặc số điện thoại đã chuẩn hóa. Hiện dùng
 * bản giả lập ({@link SimulatedCodeSender}); khi có dịch vụ email/SMS thật chỉ cần thêm một bean khác thay nó.
 */
public interface CodeSender {
    void send(String channel, String target, String message);
}
