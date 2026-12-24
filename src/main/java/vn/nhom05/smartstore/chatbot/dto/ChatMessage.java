package vn.nhom05.smartstore.chatbot.dto;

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
    public ChatMessage withDetails(AssistantDetails value) {
        return new ChatMessage(id, sequenceNo, sender, content, modelVersion, createdAt, value);
    }
}
