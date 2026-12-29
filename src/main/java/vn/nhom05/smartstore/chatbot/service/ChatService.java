package vn.nhom05.smartstore.chatbot.service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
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
import vn.nhom05.smartstore.product.dto.ProductBrief;
import vn.nhom05.smartstore.product.service.CatalogService;

@Service
public class ChatService {
    /** Câu ghi vào hội thoại khi trợ lý lỗi hoặc quá thời gian chờ. */
    static final String STILL_ANSWERING =
            "Trợ lý đang trả lời câu hỏi trước trong hội thoại này. Bạn chờ câu trả lời rồi hỏi tiếp nhé.";

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    private final ChatRepository chats;
    private final ChatProvider provider;
    private final CatalogService catalog;
    private final TransactionTemplate transaction;
    /** Hội thoại đang chờ AI trả lời (server chạy một instance); provider dựa vào đây để không chạy chồng lượt. */
    private final Set<UUID> answering = ConcurrentHashMap.newKeySet();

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

    /** Người dùng mở trợ lý: đánh thức dịch vụ AI trước khi họ gửi câu hỏi. */
    public void warmUp() {
        provider.warmUp();
    }

    public List<ChatMessage> messages(UUID userId, UUID conversationId) {
        if (!chats.isOwner(conversationId, userId)) throw ApiException.missing();
        return withStoreData(chats.messages(conversationId));
    }

    /**
     * Mỗi hội thoại chỉ một câu hỏi đang chờ AI: gửi liên tục hay mở nhiều tab thì câu sau bị từ chối (409), không lưu
     * và không gửi thêm request sang AI.
     */
    public List<ChatMessage> send(UUID userId, UUID conversationId, String content) {
        if (!answering.add(conversationId)) throw new ApiException(HttpStatus.CONFLICT, STILL_ANSWERING);
        try {
            transaction.executeWithoutResult(status -> append(userId, conversationId, "USER", content, null, null));
            // Gọi provider ngoài transaction để không giữ kết nối database trong lúc chờ phản hồi.
            var reply = replyOrRecordFailure(userId, conversationId, content);
            AssistantDetails extra = reply.details() == null ? null : withCatalogIds(reply.details());
            transaction.executeWithoutResult(status ->
                    append(userId, conversationId, "ASSISTANT", reply.content(), provider.modelVersion(), extra));
            return withStoreData(chats.messages(conversationId));
        } finally {
            answering.remove(conversationId);
        }
    }

    /**
     * Trợ lý lỗi hoặc trả lời rỗng thì vẫn ghi một câu báo lỗi vào hội thoại rồi báo lỗi như cũ: người đã rời trang
     * quay lại thấy lỗi và gửi lại được, thay vì chỉ thấy câu hỏi đang chờ mãi.
     */
    private ChatProvider.Reply replyOrRecordFailure(UUID userId, UUID conversationId, String content) {
        ChatProvider.Reply reply;
        try {
            reply = provider.reply(conversationId, content);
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
            transaction.executeWithoutResult(
                    status -> append(userId, conversationId, "ASSISTANT", ChatMessage.FAILED_REPLY, null, null));
        } catch (RuntimeException e) {
            // Hội thoại đã bị xóa trong lúc chờ: không còn chỗ ghi, giữ nguyên lỗi gốc.
            log.debug("Không ghi được câu báo lỗi của trợ lý: {}", e.getMessage());
        }
    }

    /** Đổi khoá Gold của AI sang mã sản phẩm của web (ánh xạ qua gold_key do pipeline cung cấp). */
    private AssistantDetails withCatalogIds(AssistantDetails reply) {
        if (reply.products().isEmpty()) return reply;
        return reply.withCatalogIds(catalog.productIdsByGold(reply.products().stream()
                .map(AssistantDetails.SuggestedProduct::aiProductId)
                .toList()));
    }

    /**
     * Thẻ gợi ý lấy tên, ảnh, cấu hình, nơi bán và giá từ catalog của web theo mã đã khớp; AI chỉ quyết định chọn
     * sản phẩm nào và lý do. Sản phẩm Smart Store không có thì không hiện. Catalog lỗi thì vẫn trả hội thoại với dữ
     * liệu AI đã lưu.
     */
    private List<ChatMessage> withStoreData(List<ChatMessage> messages) {
        boolean suggested = false;
        Set<String> productIds = new LinkedHashSet<>();
        for (ChatMessage message : messages) {
            if (message.details() == null) continue;
            for (AssistantDetails.SuggestedProduct product : message.details().products()) {
                suggested = true;
                if (product.productId() != null) productIds.add(product.productId());
            }
        }
        if (!suggested) return messages;
        Map<String, ProductBrief> briefs;
        try {
            briefs = productIds.isEmpty() ? Map.of() : catalog.briefsOf(productIds);
        } catch (RuntimeException e) {
            log.warn("Không đọc được catalog cho thẻ gợi ý của trợ lý: {}", e.toString());
            return messages;
        }
        return messages.stream()
                .map(m -> m.details() == null || m.details().products().isEmpty()
                        ? m
                        : m.withDetails(m.details().withStore(briefs)))
                .toList();
    }

    private void append(
            UUID userId,
            UUID conversationId,
            String sender,
            String content,
            String modelVersion,
            AssistantDetails extra) {
        if (!chats.lockIfOwner(conversationId, userId)) throw ApiException.missing();
        chats.insertMessage(
                UUID.randomUUID(),
                conversationId,
                chats.lastSequence(conversationId) + 1,
                sender,
                content,
                modelVersion,
                extra);
        chats.touch(conversationId);
    }
}
