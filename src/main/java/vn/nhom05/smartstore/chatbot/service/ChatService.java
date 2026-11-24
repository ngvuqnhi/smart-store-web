package vn.nhom05.smartstore.chatbot.service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import vn.nhom05.smartstore.chatbot.dto.ChatMessage;
import vn.nhom05.smartstore.chatbot.dto.ConversationCreated;
import vn.nhom05.smartstore.chatbot.dto.ConversationSummary;
import vn.nhom05.smartstore.chatbot.provider.ChatProvider;
import vn.nhom05.smartstore.chatbot.repository.ChatRepository;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.product.service.CatalogService;

/** Hội thoại với trợ lý: mỗi tài khoản chỉ đọc và ghi hội thoại của mình. */
@Service
public class ChatService {
    private static final int LIST_LIMIT = 100;

    private final ChatRepository chats;
    private final ChatProvider provider;
    private final CatalogService catalog;
    private final TransactionTemplate transaction;

    public ChatService(
            ChatRepository chats, ChatProvider provider, CatalogService catalog, TransactionTemplate transaction) {
        this.chats = chats;
        this.provider = provider;
        this.catalog = catalog;
        this.transaction = transaction;
    }

    public ConversationCreated create(UUID userId, String title) {
        UUID id = UUID.randomUUID();
        chats.createConversation(id, userId, title);
        return new ConversationCreated(id);
    }

    public List<ConversationSummary> conversations(UUID userId) {
        return chats.conversations(userId, LIST_LIMIT);
    }

    /** Hội thoại của người khác trả 404 như không tồn tại, để không lộ ID hợp lệ. */
    public List<ChatMessage> messages(UUID userId, UUID conversationId) {
        if (!chats.isOwner(conversationId, userId)) throw ApiException.missing();
        return chats.messages(conversationId);
    }

    /**
     * Lưu tin nhắn của khách, hỏi trợ lý, rồi lưu câu trả lời. Trợ lý được gọi ngoài transaction: khi nối API AI
     * thật, thời gian chờ trả lời không giữ khóa hội thoại và kết nối database.
     */
    public List<ChatMessage> send(UUID userId, UUID conversationId, String content) {
        transaction.executeWithoutResult(status -> append(userId, conversationId, "USER", content, null, List.of()));
        var reply = provider.reply(content);
        if (reply == null || reply.content() == null || reply.content().isBlank())
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Trợ lý chưa trả lời được. Hãy thử lại.");
        // AI có thể trả mã trùng lặp hoặc mã không có trong catalog; chỉ gắn thẻ cho sản phẩm có trong catalog.
        List<String> productIds =
                reply.productIds() == null ? List.of() : List.copyOf(new LinkedHashSet<>(reply.productIds()));
        transaction.executeWithoutResult(status -> append(
                userId,
                conversationId,
                "ASSISTANT",
                reply.content(),
                provider.modelVersion(),
                catalog.knownProducts(productIds)));
        return chats.messages(conversationId);
    }

    private void append(
            UUID userId,
            UUID conversationId,
            String sender,
            String content,
            String modelVersion,
            List<String> productIds) {
        if (!chats.lockIfOwner(conversationId, userId)) throw ApiException.missing();
        UUID messageId = UUID.randomUUID();
        chats.insertMessage(
                messageId, conversationId, chats.lastSequence(conversationId) + 1, sender, content, modelVersion);
        chats.attachProducts(messageId, productIds);
        chats.touch(conversationId);
    }
}
