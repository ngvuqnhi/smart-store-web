package vn.nhom05.smartstore.common;

import jakarta.servlet.http.HttpSession;
import java.util.UUID;

/** Khóa ngẫu nhiên của phiên trình duyệt, dùng gom hành vi và yêu cầu đề xuất của khách chưa đăng nhập. */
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
