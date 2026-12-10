package vn.nhom05.smartstore.common;

import jakarta.servlet.http.HttpSession;
import java.util.UUID;

/** Mã ngẫu nhiên gắn với phiên để ghi nhận hành vi khi chưa đăng nhập. */
public final class SessionKey {
    private static final String ATTRIBUTE = "trackingKey";

    private SessionKey() {}

    public static String of(HttpSession session) {
        synchronized (session) {
            if (session.getAttribute(ATTRIBUTE) == null)
                session.setAttribute(ATTRIBUTE, UUID.randomUUID().toString());
            return (String) session.getAttribute(ATTRIBUTE);
        }
    }
}
