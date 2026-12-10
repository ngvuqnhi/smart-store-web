package vn.nhom05.smartstore.user.service;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.user.dto.CodeSent;
import vn.nhom05.smartstore.user.provider.CodeSender;
import vn.nhom05.smartstore.user.repository.VerificationCodeRepository;

@Service
public class VerificationService {
    public enum Purpose {
        VERIFY_EMAIL("xác thực email"),
        VERIFY_PHONE("xác thực số điện thoại"),
        RESET_PASSWORD("đặt lại mật khẩu"),
        CHANGE_EMAIL("đổi email"),
        CHANGE_PHONE("đổi số điện thoại");

        private final String label;

        Purpose(String label) {
            this.label = label;
        }
    }

    static final Duration TTL = Duration.ofMinutes(10);
    public static final Duration RESEND_AFTER = Duration.ofSeconds(60);
    static final int MAX_ATTEMPTS = 5;
    static final int MAX_PER_HOUR = 5;

    private final VerificationCodeRepository codes;
    private final PasswordEncoder encoder;
    private final CodeSender sender;
    private final boolean revealCode;
    private final SecureRandom random = new SecureRandom();

    public VerificationService(
            VerificationCodeRepository codes,
            PasswordEncoder encoder,
            CodeSender sender,
            @Value("${app.verification.reveal-code:false}") boolean revealCode) {
        this.codes = codes;
        this.encoder = encoder;
        this.sender = sender;
        this.revealCode = revealCode;
    }

    @Transactional
    public CodeSent send(UUID userId, Purpose purpose, String channel, String target) {
        codes.lockUser(userId);
        Instant now = Instant.now();
        Instant last = codes.lastSentAt(userId, purpose.name());
        if (last != null && last.plus(RESEND_AFTER).isAfter(now)) {
            long wait = Duration.between(now, last.plus(RESEND_AFTER)).toSeconds() + 1;
            throw new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS, "Mã vừa được gửi. Hãy chờ " + wait + " giây để gửi lại.");
        }
        if (codes.countSentSince(userId, purpose.name(), now.minus(Duration.ofHours(1))) >= MAX_PER_HOUR)
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Đã gửi quá nhiều mã trong một giờ. Hãy thử lại sau.");
        String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        codes.insert(userId, purpose.name(), channel, target, encoder.encode(code), now.plus(TTL));
        sender.send(
                channel,
                target,
                "Mã " + purpose.label + " Smart Store của bạn là " + code + ". Mã hết hạn sau " + TTL.toMinutes()
                        + " phút. Không chia sẻ mã này cho ai.");
        return new CodeSent(channel, mask(target), TTL.toSeconds(), RESEND_AFTER.toSeconds(), revealCode ? code : null);
    }

    /** Lần nhập sai phải được lưu cả khi trả lỗi; khóa tài khoản giữ các lần gửi/xác nhận nối tiếp nhau. */
    @Transactional(noRollbackFor = ApiException.class)
    public String confirm(UUID userId, Purpose purpose, String code) {
        codes.lockUser(userId);
        var latest = codes.latestUnused(userId, purpose.name())
                .filter(c -> c.expiresAt().isAfter(Instant.now()))
                .orElseThrow(() -> ApiException.invalid("Mã đã hết hạn hoặc chưa được gửi. Hãy gửi lại mã."));
        if (latest.attempts() >= MAX_ATTEMPTS)
            throw ApiException.invalid("Đã nhập sai " + MAX_ATTEMPTS + " lần. Hãy gửi lại mã mới.");
        if (code == null || !encoder.matches(code, latest.codeHash())) {
            codes.addAttempt(latest.id());
            int left = MAX_ATTEMPTS - latest.attempts() - 1;
            throw ApiException.invalid(
                    left > 0 ? "Mã không đúng. Còn " + left + " lần thử." : "Mã không đúng. Hãy gửi lại mã mới.");
        }
        codes.markUsed(latest.id());
        return latest.target();
    }

    public static String mask(String target) {
        if (target == null) return null;
        int at = target.indexOf('@');
        if (at >= 0) return target.substring(0, Math.min(2, at)) + "***" + target.substring(at);
        if (target.length() < 7) return target;
        return target.substring(0, 3) + "****" + target.substring(target.length() - 3);
    }
}
