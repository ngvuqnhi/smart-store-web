package vn.nhom05.smartstore.chatbot.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** sender là USER hoặc ASSISTANT; products là thẻ sản phẩm kèm câu trả lời của trợ lý. */
public record ChatMessage(
        UUID id,
        int sequenceNo,
        String sender,
        String content,
        String modelVersion,
        Instant createdAt,
        List<ProductCard> products) {
    public record ProductCard(String id, String name) {}
}
