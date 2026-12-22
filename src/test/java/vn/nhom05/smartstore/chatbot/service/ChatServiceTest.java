package vn.nhom05.smartstore.chatbot.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import vn.nhom05.smartstore.chatbot.provider.ChatProvider;
import vn.nhom05.smartstore.chatbot.repository.ChatRepository;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.product.service.CatalogService;

class ChatServiceTest {
    private final UUID user = UUID.randomUUID();
    private final UUID conversation = UUID.randomUUID();
    private ChatRepository chats;
    private ChatProvider provider;
    private ChatService service;

    @BeforeEach
    void setUp() {
        chats = mock(ChatRepository.class);
        provider = mock(ChatProvider.class);
        TransactionTemplate transaction = mock(TransactionTemplate.class);
        when(transaction.execute(any())).thenAnswer(call -> {
            TransactionCallback<?> callback = call.getArgument(0);
            return callback.doInTransaction(null);
        });
        when(chats.lockIfOwner(conversation, user)).thenReturn(true);
        service = new ChatService(chats, provider, mock(CatalogService.class), transaction);
    }

    @Test
    void assistantFailureLeavesAFailureReplyInTheConversation() {
        when(provider.reply(user, conversation, "Laptop văn phòng"))
                .thenThrow(new ApiException(HttpStatus.BAD_GATEWAY, "Trợ lý đang bận"));

        assertThatThrownBy(() -> service.send(user, conversation, "Laptop văn phòng"))
                .isInstanceOf(ApiException.class);

        verify(chats)
                .insertMessage(
                        any(), eq(conversation), anyInt(), eq("USER"), eq("Laptop văn phòng"), isNull(), isNull());
        verify(chats)
                .insertMessage(
                        any(),
                        eq(conversation),
                        anyInt(),
                        eq("ASSISTANT"),
                        eq(ChatService.FAILED_REPLY),
                        isNull(),
                        isNull());
    }

    @Test
    void blankReplyAlsoLeavesAFailureReply() {
        when(provider.reply(user, conversation, "Hỏi")).thenReturn(new ChatProvider.Reply(" ", null, null));

        assertThatThrownBy(() -> service.send(user, conversation, "Hỏi")).isInstanceOf(ApiException.class);

        verify(chats)
                .insertMessage(
                        any(),
                        eq(conversation),
                        anyInt(),
                        eq("ASSISTANT"),
                        eq(ChatService.FAILED_REPLY),
                        isNull(),
                        isNull());
    }

    @Test
    void deletedConversationKeepsTheOriginalError() {
        when(provider.reply(user, conversation, "Hỏi")).thenAnswer(call -> {
            when(chats.lockIfOwner(conversation, user)).thenReturn(false);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Trợ lý đang bận");
        });

        assertThatThrownBy(() -> service.send(user, conversation, "Hỏi"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Trợ lý đang bận");
        verify(chats, never()).insertMessage(any(), any(), anyInt(), eq("ASSISTANT"), any(), any(), any());
    }
}
