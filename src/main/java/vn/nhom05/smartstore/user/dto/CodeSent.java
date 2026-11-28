package vn.nhom05.smartstore.user.dto;

/**
 * Kết quả gửi mã: target đã che bớt (cu***@example.test, 091****678), thời hạn của mã và thời gian chờ trước khi được
 * gửi lại. revealedCode chỉ có khi bật chế độ giả lập hiện mã (app.verification.reveal-code), vì chưa gửi email/SMS thật.
 */
public record CodeSent(
        String channel, String target, long expiresInSeconds, long resendInSeconds, String revealedCode) {}
