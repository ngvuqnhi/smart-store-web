package vn.nhom05.smartstore.chatbot.provider;

import java.util.Optional;
import java.util.UUID;

/** Nơi giữ phiên AI của từng hội thoại, để khởi động lại server vẫn chat tiếp được với AI trong hội thoại cũ. */
public interface AiSessionStore {
    /** Mã phiên, token (chỉ dùng phía server) và version AI trả về lần cuối. */
    record AiSession(String id, String token, long version) {}

    Optional<AiSession> aiSession(UUID conversationId);

    void saveAiSession(UUID conversationId, AiSession session);
}
