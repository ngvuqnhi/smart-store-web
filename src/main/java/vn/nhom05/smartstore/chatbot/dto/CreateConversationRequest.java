package vn.nhom05.smartstore.chatbot.dto;

import jakarta.validation.constraints.Size;

public record CreateConversationRequest(@Size(max = 200) String title) {}
