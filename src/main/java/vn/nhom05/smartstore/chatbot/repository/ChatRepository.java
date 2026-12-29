package vn.nhom05.smartstore.chatbot.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.nhom05.smartstore.chatbot.dto.AssistantDetails;
import vn.nhom05.smartstore.chatbot.dto.ChatMessage;
import vn.nhom05.smartstore.chatbot.dto.ConversationSummary;
import vn.nhom05.smartstore.chatbot.provider.AiSessionStore;
import vn.nhom05.smartstore.common.Rows;

@Repository
public class ChatRepository implements AiSessionStore {
    private static final Logger log = LoggerFactory.getLogger(ChatRepository.class);

    private final JdbcTemplate db;
    private final ObjectMapper json;

    public ChatRepository(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    public void createConversation(UUID id, UUID userId, String title) {
        db.update("INSERT INTO app.chat_conversations(id,user_id,title) VALUES (?,?,?)", id, userId, title);
    }

    public List<ConversationSummary> conversations(UUID userId, int limit, long offset) {
        return db.query(
                "SELECT id,title,created_at,updated_at FROM app.chat_conversations WHERE user_id=?"
                        + " ORDER BY updated_at DESC, id LIMIT ? OFFSET ?",
                (r, n) -> new ConversationSummary(
                        r.getObject("id", UUID.class),
                        r.getString("title"),
                        Rows.instant(r, "created_at"),
                        Rows.instant(r, "updated_at")),
                userId,
                limit,
                offset);
    }

    public boolean isOwner(UUID conversationId, UUID userId) {
        return !db.queryForList(
                        "SELECT id FROM app.chat_conversations WHERE id=? AND user_id=?", conversationId, userId)
                .isEmpty();
    }

    public boolean lockIfOwner(UUID conversationId, UUID userId) {
        return !db.queryForList(
                        "SELECT id FROM app.chat_conversations WHERE id=? AND user_id=? FOR UPDATE",
                        conversationId,
                        userId)
                .isEmpty();
    }

    public int lastSequence(UUID conversationId) {
        return db.queryForObject(
                "SELECT coalesce(max(sequence_no),0) FROM app.chat_messages WHERE conversation_id=?",
                Integer.class,
                conversationId);
    }

    public void insertMessage(
            UUID id,
            UUID conversationId,
            int sequenceNo,
            String sender,
            String content,
            String modelVersion,
            AssistantDetails details) {
        db.update(
                "INSERT INTO app.chat_messages(id,conversation_id,sequence_no,sender,content,model_version,details)"
                        + " VALUES (?,?,?,?,?,?,?::jsonb)",
                id,
                conversationId,
                sequenceNo,
                sender,
                content,
                modelVersion,
                toJson(details));
    }

    private String toJson(AssistantDetails details) {
        if (details == null) return null;
        try {
            return json.writeValueAsString(details);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Không ghi được phần đi kèm câu trả lời", e);
        }
    }

    /** Dữ liệu hỏng hoặc khác định dạng thì bỏ qua phần đi kèm, vẫn hiện nội dung câu trả lời. */
    private AssistantDetails fromJson(String value) {
        if (value == null) return null;
        try {
            return json.readValue(value, AssistantDetails.class);
        } catch (JsonProcessingException e) {
            log.warn("Bỏ qua details không đọc được của tin nhắn chat: {}", e.getOriginalMessage());
            return null;
        }
    }

    /** Token phiên AI chỉ đọc ở đây cho provider; các truy vấn trả về trình duyệt không chọn các cột ai_*. */
    @Override
    public Optional<AiSession> aiSession(UUID conversationId) {
        return db
                .query(
                        "SELECT ai_session_id,ai_session_token,ai_version FROM app.chat_conversations"
                                + " WHERE id=? AND ai_session_id IS NOT NULL",
                        (r, n) -> new AiSession(
                                r.getString("ai_session_id"), r.getString("ai_session_token"), r.getLong("ai_version")),
                        conversationId)
                .stream()
                .findFirst();
    }

    @Override
    public void saveAiSession(UUID conversationId, AiSession session) {
        db.update(
                "UPDATE app.chat_conversations SET ai_session_id=?,ai_session_token=?,ai_version=? WHERE id=?",
                session.id(),
                session.token(),
                session.version(),
                conversationId);
    }

    public void touch(UUID conversationId) {
        db.update("UPDATE app.chat_conversations SET updated_at=now() WHERE id=?", conversationId);
    }

    public List<ChatMessage> messages(UUID conversationId) {
        return db.query(
                "SELECT id,sequence_no,sender,content,model_version,created_at,details::text AS details"
                        + " FROM app.chat_messages WHERE conversation_id=? ORDER BY sequence_no",
                (r, n) -> new ChatMessage(
                        r.getObject("id", UUID.class),
                        r.getInt("sequence_no"),
                        r.getString("sender"),
                        r.getString("content"),
                        r.getString("model_version"),
                        Rows.instant(r, "created_at"),
                        fromJson(r.getString("details"))),
                conversationId);
    }
}
