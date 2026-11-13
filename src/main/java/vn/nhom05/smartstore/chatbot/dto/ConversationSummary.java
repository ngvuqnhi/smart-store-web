package vn.nhom05.smartstore.chatbot.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import java.time.Instant;
import java.util.UUID;

/** Một hội thoại trong danh sách (khóa JSON snake_case như account.js và chatbot.js đang đọc). */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record ConversationSummary(UUID id, String title, Instant createdAt, Instant updatedAt) {}
