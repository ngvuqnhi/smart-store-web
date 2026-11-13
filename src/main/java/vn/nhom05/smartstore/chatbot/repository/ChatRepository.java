package vn.nhom05.smartstore.chatbot.repository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;
import vn.nhom05.smartstore.chatbot.dto.ChatMessage;
import vn.nhom05.smartstore.chatbot.dto.ChatMessage.ProductCard;
import vn.nhom05.smartstore.chatbot.dto.ConversationSummary;
import vn.nhom05.smartstore.common.Rows;
import vn.nhom05.smartstore.config.CatalogSchema;

/** Truy cập app.chat_conversations, app.chat_messages và app.chat_message_products. */
@Repository
public class ChatRepository {
    private final JdbcTemplate db;
    private final CatalogSchema schema;

    public ChatRepository(JdbcTemplate db, CatalogSchema schema) {
        this.db = db;
        this.schema = schema;
    }

    public void createConversation(UUID id, UUID userId, String title) {
        db.update("INSERT INTO app.chat_conversations(id,user_id,title) VALUES (?,?,?)", id, userId, title);
    }

    public List<ConversationSummary> conversations(UUID userId, int limit) {
        return db.query(
                "SELECT id,title,created_at,updated_at FROM app.chat_conversations WHERE user_id=? ORDER BY updated_at DESC LIMIT ?",
                (r, n) -> new ConversationSummary(
                        r.getObject("id", UUID.class),
                        r.getString("title"),
                        Rows.instant(r, "created_at"),
                        Rows.instant(r, "updated_at")),
                userId,
                limit);
    }

    public boolean isOwner(UUID conversationId, UUID userId) {
        return !db.queryForList(
                        "SELECT id FROM app.chat_conversations WHERE id=? AND user_id=?", conversationId, userId)
                .isEmpty();
    }

    /** Như isOwner, đồng thời khóa hội thoại đến hết transaction để hai tin nhắn không trùng sequence_no. */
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
            UUID id, UUID conversationId, int sequenceNo, String sender, String content, String modelVersion) {
        db.update(
                "INSERT INTO app.chat_messages(id,conversation_id,sequence_no,sender,content,model_version) VALUES (?,?,?,?,?,?)",
                id,
                conversationId,
                sequenceNo,
                sender,
                content,
                modelVersion);
    }

    /** Lọc danh sách mã sản phẩm, chỉ giữ mã đang bán trong catalog, giữ nguyên thứ tự. */
    public List<String> activeProducts(List<String> productIds) {
        if (productIds.isEmpty()) return List.of();
        Set<String> active = Set.copyOf(db.queryForList(
                "SELECT product_key::text FROM public.products WHERE is_active AND product_key::text IN ("
                        .replace("public.", schema.name() + ".")
                        + String.join(",", Collections.nCopies(productIds.size(), "?")) + ")",
                String.class,
                productIds.toArray()));
        return productIds.stream().filter(active::contains).toList();
    }

    public void attachProducts(UUID messageId, List<String> productIds) {
        int position = 0;
        for (String productId : productIds)
            db.update(
                    "INSERT INTO app.chat_message_products(message_id,product_key,position) VALUES (?,?,?)",
                    messageId,
                    productId,
                    ++position);
    }

    public void touch(UUID conversationId) {
        db.update("UPDATE app.chat_conversations SET updated_at=now() WHERE id=?", conversationId);
    }

    public List<ChatMessage> messages(UUID conversationId) {
        // Lấy thẻ sản phẩm của cả hội thoại bằng một truy vấn, rồi gắn vào từng tin nhắn.
        Map<UUID, List<ProductCard>> cards = new HashMap<>();
        RowCallbackHandler collect =
                r -> cards.computeIfAbsent(r.getObject("message_id", UUID.class), k -> new ArrayList<>())
                        .add(new ProductCard(r.getString("id"), r.getString("name")));
        db.query(
                ("""
                SELECT cp.message_id,p.product_key AS id,p.product_name AS name
                FROM app.chat_message_products cp JOIN app.chat_messages m ON m.id=cp.message_id
                JOIN public.products p ON p.product_key::text=cp.product_key
                WHERE m.conversation_id=? ORDER BY cp.message_id,cp.position
                """).replace("public.", schema.name() + "."),
                collect,
                conversationId);
        return db.query(
                "SELECT id,sequence_no,sender,content,model_version,created_at FROM app.chat_messages WHERE conversation_id=? ORDER BY sequence_no",
                (r, n) -> {
                    UUID id = r.getObject("id", UUID.class);
                    return new ChatMessage(
                            id,
                            r.getInt("sequence_no"),
                            r.getString("sender"),
                            r.getString("content"),
                            r.getString("model_version"),
                            Rows.instant(r, "created_at"),
                            cards.getOrDefault(id, List.of()));
                },
                conversationId);
    }
}
