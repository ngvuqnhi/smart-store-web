package vn.nhom05.smartstore.chatbot.provider;

import java.util.List;

/** Nguồn trả lời của trợ lý; đổi triển khai (ví dụ dịch vụ AI) mà không phải sửa service. */
public interface ChatProvider {
    record Reply(String content, List<String> productIds) {}

    Reply reply(String message);

    String modelVersion();
}
