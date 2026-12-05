package vn.nhom05.smartstore.user.provider;

/** Kênh gửi mã xác thực qua email hoặc SMS; bản hiện tại chỉ ghi log. */
public interface CodeSender {
    void send(String channel, String target, String message);
}
