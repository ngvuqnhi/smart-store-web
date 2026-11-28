package vn.nhom05.smartstore.user.provider;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Gửi giả lập: chưa có dịch vụ email/SMS thật (nhóm chọn giả lập cho đồ án), nên nội dung tin được ghi vào log máy chủ.
 * Khi bật app.verification.reveal-code, mã còn được trả kèm phản hồi để màn hình demo hiển thị.
 */
@Component
public class SimulatedCodeSender implements CodeSender {
    private static final Logger log = LoggerFactory.getLogger(SimulatedCodeSender.class);

    @Override
    public void send(String channel, String target, String message) {
        log.info("[{} giả lập] gửi tới {}: {}", channel.equals("SMS") ? "SMS" : "Email", target, message);
    }
}
