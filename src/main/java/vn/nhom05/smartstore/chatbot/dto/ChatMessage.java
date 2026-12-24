package vn.nhom05.smartstore.chatbot.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/** Tin nhắn của hội thoại; {@code details} là các bước và sản phẩm trợ lý AI gợi ý (null với tin USER). */
public record ChatMessage(
        UUID id,
        int sequenceNo,
        String sender,
        String content,
        String modelVersion,
        Instant createdAt,
        AssistantDetails details) {
    /** Web ghi khi gọi AI thất bại (lỗi mạng, hết thời gian chờ, AI trả lỗi). */
    public static final String FAILED_REPLY = "Trợ lý chưa trả lời được câu này. Bạn gửi lại câu hỏi nhé.";

    /** Thay câu trả lời khi AI báo nguồn dữ liệu chưa sẵn sàng ({@code source_unavailable}) hoặc trả câu rỗng. */
    public static final String UNAVAILABLE = "Trợ lý AI tạm thời chưa trả lời được. Bạn thử lại sau ít phút nhé.";

    /** Câu trả lời lỗi: giao diện hiện nút "Gửi lại" để hỏi lại đúng câu trước đó. */
    @JsonProperty(value = "failed", access = JsonProperty.Access.READ_ONLY)
    public boolean failed() {
        return "ASSISTANT".equals(sender) && (FAILED_REPLY.equals(content) || UNAVAILABLE.equals(content));
    }

    public ChatMessage withDetails(AssistantDetails value) {
        return new ChatMessage(id, sequenceNo, sender, content, modelVersion, createdAt, value);
    }
}
