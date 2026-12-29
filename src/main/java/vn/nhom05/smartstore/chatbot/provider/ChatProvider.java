package vn.nhom05.smartstore.chatbot.provider;

import java.util.UUID;
import vn.nhom05.smartstore.chatbot.dto.AssistantDetails;

/** Nguồn trả lời của trợ lý; đổi triển khai (ví dụ dịch vụ AI) mà không phải sửa service. */
public interface ChatProvider {
    /** {@code details}: các bước và sản phẩm gợi ý kèm câu trả lời, null nếu không có. */
    record Reply(String content, AssistantDetails details) {}

    /** {@code conversationId} giúp provider giữ ngữ cảnh nhiều lượt; có thể null khi gọi lẻ. */
    Reply reply(UUID conversationId, String message);

    /** Đánh thức dịch vụ AI khi người dùng mở trợ lý, để câu hỏi đầu không phải chờ AI khởi động; mặc định không làm gì. */
    default void warmUp() {}

    /** Phiên bản mô hình lưu cùng câu trả lời; null khi không có AI. */
    String modelVersion();
}
