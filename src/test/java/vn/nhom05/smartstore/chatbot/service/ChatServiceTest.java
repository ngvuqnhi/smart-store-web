package vn.nhom05.smartstore.chatbot.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import vn.nhom05.smartstore.chatbot.dto.AssistantDetails;
import vn.nhom05.smartstore.chatbot.dto.AssistantDetails.SuggestedProduct;
import vn.nhom05.smartstore.chatbot.dto.ChatMessage;
import vn.nhom05.smartstore.chatbot.provider.ChatProvider;
import vn.nhom05.smartstore.chatbot.repository.ChatRepository;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.product.dto.Offer;
import vn.nhom05.smartstore.product.dto.ProductBrief;
import vn.nhom05.smartstore.product.dto.ProductCard;
import vn.nhom05.smartstore.product.service.CatalogService;

class ChatServiceTest {
    private final UUID user = UUID.randomUUID();
    private final UUID conversation = UUID.randomUUID();
    private ChatRepository chats;
    private ChatProvider provider;
    private CatalogService catalog;
    private ChatService service;

    @BeforeEach
    void setUp() {
        chats = mock(ChatRepository.class);
        provider = mock(ChatProvider.class);
        TransactionTemplate transaction = mock(TransactionTemplate.class);
        doAnswer(call -> {
                    Consumer<TransactionStatus> callback = call.getArgument(0);
                    callback.accept(null);
                    return null;
                })
                .when(transaction)
                .executeWithoutResult(any());
        when(chats.lockIfOwner(conversation, user)).thenReturn(true);
        catalog = mock(CatalogService.class);
        service = new ChatService(chats, provider, catalog, transaction);
    }

    @Test
    void assistantFailureLeavesAFailureReplyInTheConversation() {
        when(provider.reply(conversation, "Laptop văn phòng"))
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
                        eq(ChatMessage.FAILED_REPLY),
                        isNull(),
                        isNull());
    }

    @Test
    void secondQuestionWhileAiIsAnsweringIsRejectedWithoutSavingOrCallingAi() {
        when(provider.reply(conversation, "Câu 1")).thenAnswer(call -> {
            assertThatThrownBy(() -> service.send(user, conversation, "Câu 2"))
                    .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatusCode())
                            .isEqualTo(HttpStatus.CONFLICT));
            throw new ApiException(HttpStatus.BAD_GATEWAY, "AI lỗi");
        });
        when(provider.reply(conversation, "Câu 3")).thenReturn(new ChatProvider.Reply("Đã trả lời", null));

        assertThatThrownBy(() -> service.send(user, conversation, "Câu 1")).isInstanceOf(ApiException.class);
        service.send(user, conversation, "Câu 3");

        verify(provider, never()).reply(conversation, "Câu 2");
        verify(chats, never()).insertMessage(any(), any(), anyInt(), eq("USER"), eq("Câu 2"), any(), any());
        verify(chats).insertMessage(any(), eq(conversation), anyInt(), eq("ASSISTANT"), eq("Đã trả lời"), any(), any());
    }

    @Test
    void failedRepliesAreMarkedForTheResendButton() throws Exception {
        var json = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        Instant now = Instant.now();
        var failed = new ChatMessage(UUID.randomUUID(), 2, "ASSISTANT", ChatMessage.FAILED_REPLY, null, now, null);
        var unavailable = new ChatMessage(UUID.randomUUID(), 2, "ASSISTANT", ChatMessage.UNAVAILABLE, "m", now, null);
        var answered = new ChatMessage(UUID.randomUUID(), 2, "ASSISTANT", "Có 2 mẫu", "m", now, null);
        var question = new ChatMessage(UUID.randomUUID(), 1, "USER", ChatMessage.FAILED_REPLY, null, now, null);

        assertThat(json.writeValueAsString(failed)).contains("\"failed\":true");
        assertThat(unavailable.failed()).isTrue();
        assertThat(answered.failed()).isFalse();
        assertThat(question.failed()).as("chỉ tin của trợ lý").isFalse();
    }

    @Test
    void blankReplyAlsoLeavesAFailureReply() {
        when(provider.reply(conversation, "Hỏi")).thenReturn(new ChatProvider.Reply(" ", null));

        assertThatThrownBy(() -> service.send(user, conversation, "Hỏi")).isInstanceOf(ApiException.class);

        verify(chats)
                .insertMessage(
                        any(),
                        eq(conversation),
                        anyInt(),
                        eq("ASSISTANT"),
                        eq(ChatMessage.FAILED_REPLY),
                        isNull(),
                        isNull());
    }

    @Test
    void answerIsSavedWithWebIdsInsteadOfAiKeys() {
        SuggestedProduct fromAi =
                new SuggestedProduct("Laptop A", "A", null, null, List.of(), "Nhẹ", List.of(), "gold-p");
        when(provider.reply(conversation, "Hỏi"))
                .thenReturn(new ChatProvider.Reply(
                        "Có 1 mẫu", new AssistantDetails("recommended", List.of(), List.of(fromAi))));
        when(provider.modelVersion()).thenReturn("advisor-v2");
        when(catalog.productIdsByGold(List.of("gold-p"))).thenReturn(Map.of("gold-p", "10"));

        service.send(user, conversation, "Hỏi");

        ArgumentCaptor<AssistantDetails> saved = ArgumentCaptor.forClass(AssistantDetails.class);
        verify(chats)
                .insertMessage(
                        any(),
                        eq(conversation),
                        anyInt(),
                        eq("ASSISTANT"),
                        eq("Có 1 mẫu"),
                        eq("advisor-v2"),
                        saved.capture());
        SuggestedProduct product = saved.getValue().products().getFirst();
        assertThat(product.productId()).isEqualTo("10");
        assertThat(product.reason()).isEqualTo("Nhẹ");
    }

    @Test
    void deletedConversationKeepsTheOriginalError() {
        when(provider.reply(conversation, "Hỏi")).thenAnswer(call -> {
            when(chats.lockIfOwner(conversation, user)).thenReturn(false);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Trợ lý đang bận");
        });

        assertThatThrownBy(() -> service.send(user, conversation, "Hỏi"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Trợ lý đang bận");
        verify(chats, never()).insertMessage(any(), any(), anyInt(), eq("ASSISTANT"), any(), any(), any());
    }

    private static SuggestedProduct suggested(String name, String productId) {
        return new SuggestedProduct(
                name,
                "AI brand",
                new BigDecimal("9990000"),
                "IN_STOCK",
                List.of("RAM 8 GB"),
                "Lý do của AI",
                List.of("Pin chưa rõ"),
                null,
                productId,
                null);
    }

    private static Offer offer(String id, String supplier, String price, boolean active, boolean displayUnit) {
        return new Offer(
                id,
                "12",
                "s-" + supplier,
                supplier,
                price == null ? null : new BigDecimal(price),
                null,
                "UNKNOWN",
                "https://shop.example/" + id,
                "2026-12-20T00:00:00Z",
                active,
                displayUnit);
    }

    private static ProductBrief brief(String id, Offer best) {
        return new ProductBrief(
                new ProductCard(
                        id,
                        "Tên trên web",
                        "Dell",
                        "c1",
                        "Laptop",
                        "laptop",
                        "https://img.example/a.jpg",
                        3,
                        best,
                        "RAM 16 GB",
                        1,
                        "c0",
                        "Máy tính"),
                List.of("Core i5-1235U", "RAM 16 GB"));
    }

    private void storedReply(SuggestedProduct... products) {
        when(chats.isOwner(conversation, user)).thenReturn(true);
        when(chats.messages(conversation))
                .thenReturn(List.of(
                        new ChatMessage(UUID.randomUUID(), 1, "USER", "Laptop", null, Instant.now(), null),
                        new ChatMessage(
                                UUID.randomUUID(),
                                2,
                                "ASSISTANT",
                                "Có mấy mẫu",
                                "m",
                                Instant.now(),
                                new AssistantDetails("recommended", List.of("Tìm"), List.of(products)))));
    }

    @Test
    void suggestionTableUsesWebDataAndKeepsTheAiReason() {
        storedReply(
                suggested("Tên của AI", "10"), suggested("Máy chưa có trên web", null), suggested("Máy đã ẩn", "11"));
        Offer best = offer("21", "Shop B", "8500000", true, false);
        when(catalog.briefsOf(Set.of("10", "11"))).thenReturn(Map.of("10", brief("12", best)));

        var details = service.messages(user, conversation).get(1).details();
        var products = details.products();

        var store = products.get(0).store();
        assertThat(store.productId()).as("sản phẩm đã chuyển sang mã mới").isEqualTo("12");
        assertThat(store.name()).isEqualTo("Tên trên web");
        assertThat(store.imageUrl()).isEqualTo("https://img.example/a.jpg");
        assertThat(store.specs()).containsExactly("Core i5-1235U", "RAM 16 GB");
        assertThat(store.retailerCount()).isEqualTo(3);
        assertThat(store.bestOffer())
                .as("một giá: giá tốt nhất như trang chi tiết")
                .isEqualTo(best);
        assertThat(products.get(0).reason()).isEqualTo("Lý do của AI");
        assertThat(products.get(0).limitations()).containsExactly("Pin chưa rõ");
        assertThat(products).as("bỏ máy chưa khớp catalog và máy đã ẩn").hasSize(1);
        assertThat(details.hiddenCount()).isEqualTo(2);
    }

    @Test
    void productWithoutOfferHasNoPriceAndUnpricedOfferKeepsItsSeller() {
        storedReply(suggested("A", "10"), suggested("B", "13"));
        when(catalog.briefsOf(Set.of("10", "13")))
                .thenReturn(Map.of(
                        "10", brief("10", Offer.none("10")),
                        "13", brief("13", offer("23", "Shop A", null, true, false))));

        var products = service.messages(user, conversation).get(1).details().products();

        assertThat(products.get(0).store().bestOffer()).as("chưa có chào bán").isNull();
        assertThat(products.get(1).store().bestOffer().price())
                .as("Liên hệ nhà bán")
                .isNull();
        assertThat(products.get(1).store().bestOffer().supplierName()).isEqualTo("Shop A");
    }

    @Test
    void catalogFailureStillReturnsTheConversationWithAiData() {
        storedReply(suggested("A", "10"));
        when(catalog.briefsOf(any())).thenThrow(new IllegalStateException("catalog down"));

        var messages = service.messages(user, conversation);

        assertThat(messages).hasSize(2);
        assertThat(messages.get(1).details().products().getFirst().store()).isNull();
        assertThat(messages.get(1).details().products().getFirst().name()).isEqualTo("A");
        assertThat(messages.get(1).details().hiddenCount()).isZero();
    }

    @Test
    void repliesWithoutMappedProductsSkipTheCatalogAndShowNoProduct() {
        storedReply(suggested("A", null));

        var details = service.messages(user, conversation).get(1).details();

        verifyNoInteractions(catalog);
        assertThat(details.products()).isEmpty();
        assertThat(details.hiddenCount()).isEqualTo(1);
    }
}
