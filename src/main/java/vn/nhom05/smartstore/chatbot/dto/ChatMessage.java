package vn.nhom05.smartstore.chatbot.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ChatMessage(
        UUID id,
        int sequenceNo,
        String sender,
        String content,
        String modelVersion,
        Instant createdAt,
        List<ProductCard> products,
        AssistantDetails details) {
    public record ProductCard(String id, String name) {}

    public ChatMessage withDetails(AssistantDetails value) {
        return new ChatMessage(id, sequenceNo, sender, content, modelVersion, createdAt, products, value);
    }
}
