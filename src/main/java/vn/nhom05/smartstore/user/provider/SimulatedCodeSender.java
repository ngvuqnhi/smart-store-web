package vn.nhom05.smartstore.user.provider;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Gửi mã xác thực giả lập: chỉ ghi log, chưa gửi email hoặc SMS thật. */
@Component
public class SimulatedCodeSender implements CodeSender {
    private static final Logger log = LoggerFactory.getLogger(SimulatedCodeSender.class);

    @Override
    public void send(String channel, String target, String message) {
        log.info("[{} giả lập] gửi tới {}: {}", channel.equals("SMS") ? "SMS" : "Email", target, message);
    }
}
