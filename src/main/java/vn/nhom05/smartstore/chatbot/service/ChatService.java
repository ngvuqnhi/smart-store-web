package vn.nhom05.smartstore.chatbot.service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
import vn.nhom05.smartstore.common.Paging;
import vn.nhom05.smartstore.product.service.CatalogService;

@Service
public class ChatService {
    /** Câu ghi vào hội thoại khi trợ lý lỗi hoặc quá thời gian chờ. */
    static final String FAILED_REPLY = "Trợ lý chưa trả lời được câu này. Bạn gửi lại câu hỏi nhé.";

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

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

    public List<ConversationSummary> conversations(UUID userId, int page, int size) {
        return chats.conversations(userId, size, Paging.offset(page, size));
    }

    public List<ChatMessage> messages(UUID userId, UUID conversationId) {
        if (!chats.isOwner(conversationId, userId)) throw ApiException.missing();
        return chats.messages(conversationId);
    }

    public List<ChatMessage> send(UUID userId, UUID conversationId, String content) {
        transaction.execute(status -> append(userId, conversationId, "USER", content, null, List.of(), null));
        // Gọi provider ngoài transaction để không giữ kết nối database trong lúc chờ phản hồi.
        var reply = replyOrRecordFailure(userId, conversationId, content);
        List<String> productIds =
                reply.productIds() == null ? List.of() : List.copyOf(new LinkedHashSet<>(reply.productIds()));
        AssistantDetails extra = reply.details() == null ? null : withCatalogIds(reply.details());
        transaction.execute(status -> append(
                userId,
                conversationId,
                "ASSISTANT",
                reply.content(),
                provider.modelVersion(),
                catalog.knownProducts(productIds),
                extra));
        return chats.messages(conversationId);
    }

    /**
     * Trợ lý lỗi hoặc trả lời rỗng thì vẫn ghi một câu báo lỗi vào hội thoại rồi báo lỗi như cũ: người đã rời trang
     * quay lại thấy lỗi và gửi lại được, thay vì chỉ thấy câu hỏi đang chờ mãi.
     */
    private ChatProvider.Reply replyOrRecordFailure(UUID userId, UUID conversationId, String content) {
        ChatProvider.Reply reply;
        try {
            reply = provider.reply(userId, conversationId, content);
        } catch (RuntimeException e) {
            recordFailure(userId, conversationId);
            throw e;
        }
        if (reply == null || reply.content() == null || reply.content().isBlank()) {
            recordFailure(userId, conversationId);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Trợ lý chưa trả lời được. Hãy thử lại.");
        }
        return reply;
    }

    private void recordFailure(UUID userId, UUID conversationId) {
        try {
            transaction.execute(
                    status -> append(userId, conversationId, "ASSISTANT", FAILED_REPLY, null, List.of(), null));
        } catch (RuntimeException e) {
            // Hội thoại đã bị xóa trong lúc chờ: không còn chỗ ghi, giữ nguyên lỗi gốc.
            log.debug("Không ghi được câu báo lỗi của trợ lý: {}", e.getMessage());
        }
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

    private UUID append(
            UUID userId,
            UUID conversationId,
            String sender,
            String content,
            String modelVersion,
            List<String> productIds,
            AssistantDetails extra) {
        if (!chats.lockIfOwner(conversationId, userId)) throw ApiException.missing();
        UUID messageId = UUID.randomUUID();
        chats.insertMessage(
                messageId,
                conversationId,
                chats.lastSequence(conversationId) + 1,
                sender,
                content,
                modelVersion,
                extra);
        chats.attachProducts(messageId, productIds);
        chats.touch(conversationId);
        return messageId;
    }
}
