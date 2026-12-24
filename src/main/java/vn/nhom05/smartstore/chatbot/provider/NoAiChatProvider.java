package vn.nhom05.smartstore.chatbot.provider;

import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

/**
 * Dùng khi web chưa cấu hình địa chỉ trợ lý AI ({@code app.ai.base-url} trống, ví dụ chạy trên máy hoặc khi test): chỉ
 * báo chưa kết nối AI, không tự gợi ý sản phẩm.
 */
@Component
@ConditionalOnExpression("'${app.ai.base-url:}' == ''")
public class NoAiChatProvider implements ChatProvider {
    static final String NOT_CONNECTED =
            "Trợ lý chưa kết nối với AI nên chưa trả lời được. Bạn có thể tìm sản phẩm ở trang Sản phẩm trong lúc chờ.";

    @Override
    public String modelVersion() {
        return null;
    }

    @Override
    public Reply reply(UUID conversationId, String message) {
        return new Reply(NOT_CONNECTED, null);
    }
}
