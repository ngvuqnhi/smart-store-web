package vn.nhom05.smartstore.chatbot.service;

import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import vn.nhom05.smartstore.chatbot.dto.AssistantDetails;
import vn.nhom05.smartstore.chatbot.dto.ChatMessage;
import vn.nhom05.smartstore.chatbot.dto.ConversationCreated;
import vn.nhom05.smartstore.chatbot.dto.ConversationSummary;
import vn.nhom05.smartstore.chatbot.provider.ChatProvider;
import vn.nhom05.smartstore.chatbot.repository.ChatRepository;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.common.ExpiringCache;
import vn.nhom05.smartstore.common.Paging;
import vn.nhom05.smartstore.product.service.CatalogService;

@Service
public class ChatService {

    private final ChatRepository chats;
    private final ChatProvider provider;
    private final CatalogService catalog;
    private final TransactionTemplate transaction;
    /** Bước xử lý và sản phẩm AI gợi ý theo từng tin; chỉ giữ trong RAM (chưa có cột lưu trong database). */
    private final ExpiringCache<UUID, AssistantDetails> details = new ExpiringCache<>(Duration.ofHours(6), 20_000);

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

    public List<ConversationSummary> conversations(UUID userId, int page, int size) {
        return chats.conversations(userId, size, Paging.offset(page, size));
    }

    public List<ChatMessage> messages(UUID userId, UUID conversationId) {
        if (!chats.isOwner(conversationId, userId)) throw ApiException.missing();
        return withDetails(chats.messages(conversationId));
    }

    public List<ChatMessage> send(UUID userId, UUID conversationId, String content) {
        transaction.execute(status -> append(userId, conversationId, "USER", content, null, List.of()));
        // Gọi provider ngoài transaction để không giữ kết nối database trong lúc chờ phản hồi.
        var reply = provider.reply(userId, conversationId, content);
        if (reply == null || reply.content() == null || reply.content().isBlank())
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Trợ lý chưa trả lời được. Hãy thử lại.");
        List<String> productIds =
                reply.productIds() == null ? List.of() : List.copyOf(new LinkedHashSet<>(reply.productIds()));
        UUID messageId = transaction.execute(status -> append(
                userId,
                conversationId,
                "ASSISTANT",
                reply.content(),
                provider.modelVersion(),
                catalog.knownProducts(productIds)));
        if (reply.details() != null && messageId != null) details.put(messageId, withCatalogIds(reply.details()));
        return withDetails(chats.messages(conversationId));
    }

    /** Đổi khoá Gold của AI sang mã sản phẩm, mã tin đăng của web để mở trang, lưu yêu thích, thêm vào giỏ. */
    private AssistantDetails withCatalogIds(AssistantDetails reply) {
        if (reply.products().isEmpty()) return reply;
        return reply.withCatalogIds(
                catalog.productIdsByGold(reply.products().stream()
                        .map(AssistantDetails.SuggestedProduct::aiProductId)
                        .toList()),
                catalog.offerIdsByGold(reply.products().stream()
                        .map(AssistantDetails.SuggestedProduct::aiListingId)
                        .toList()));
    }

    private List<ChatMessage> withDetails(List<ChatMessage> messages) {
        return messages.stream()
                .map(message -> {
                    AssistantDetails extra = details.get(message.id());
                    return extra == null ? message : message.withDetails(extra);
                })
                .toList();
    }

    private UUID append(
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
        return messageId;
    }
}
