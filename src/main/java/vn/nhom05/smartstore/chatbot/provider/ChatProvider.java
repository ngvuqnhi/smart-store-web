package vn.nhom05.smartstore.chatbot.provider;

import java.util.List;
import java.util.UUID;
import vn.nhom05.smartstore.chatbot.dto.AssistantDetails;

/** Nguồn trả lời của trợ lý; đổi triển khai (ví dụ dịch vụ AI) mà không phải sửa service. */
public interface ChatProvider {
    record Reply(String content, List<String> productIds, AssistantDetails details) {
        public Reply(String content, List<String> productIds) {
            this(content, productIds, null);
        }
    }

    /** {@code conversationId} giúp provider giữ ngữ cảnh nhiều lượt; có thể null khi gọi lẻ. */
    Reply reply(UUID conversationId, String message);

    default Reply reply(String message) {
        return reply(null, message);
    }

    String modelVersion();
}
