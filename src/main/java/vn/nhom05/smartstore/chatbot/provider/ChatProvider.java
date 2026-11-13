package vn.nhom05.smartstore.chatbot.provider;

import java.util.List;

/**
 * Nguồn trả lời của trợ lý. Khi nối API chat của nhóm AI, viết một lớp mới implements interface này
 * (và bỏ @Component ở lớp cũ); controller, service, database và giao diện không phải đổi.
 */
public interface ChatProvider {
    /** content: câu trả lời; productIds: mã sản phẩm để hiện thẻ (service bỏ qua mã không có trong catalog). */
    record Reply(String content, List<String> productIds) {}

    Reply reply(String message);

    String modelVersion();
}
