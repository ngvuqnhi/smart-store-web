package vn.nhom05.smartstore.recommendation.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import vn.nhom05.smartstore.chatbot.dto.AssistantDetails;
import vn.nhom05.smartstore.chatbot.dto.AssistantDetails.SuggestedProduct;
import vn.nhom05.smartstore.chatbot.provider.ChatProvider;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.preference.service.ExplicitProfileService;
import vn.nhom05.smartstore.product.dto.Offer;
import vn.nhom05.smartstore.product.service.CatalogService;
import vn.nhom05.smartstore.recommendation.provider.RecommendationProvider.Input;
import vn.nhom05.smartstore.recommendation.provider.RecommendationProvider.Outcome;
import vn.nhom05.smartstore.recommendation.provider.RecommendationProvider.Result;

class AiRecommendationProviderTest {
    private static final String GOLD_A = "a".repeat(64);
    private static final String GOLD_B = "b".repeat(64);
    private static final String LISTING_A2 = "c".repeat(64);
    private static final UUID USER = UUID.randomUUID();

    /** AI giả: ghi lại câu hỏi và mã tài khoản, trả lời theo kịch bản hoặc ném lỗi. */
    private static final class FakeAdvisor implements ChatProvider {
        final List<String> questions = new ArrayList<>();
        UUID subject;
        Reply reply;
        RuntimeException failure;

        @Override
        public Reply reply(UUID conversationId, String message) {
            return reply(null, conversationId, message);
        }

        @Override
        public Reply reply(UUID subjectId, UUID conversationId, String message) {
            subject = subjectId;
            questions.add(message);
            if (failure != null) throw failure;
            return reply;
        }

        @Override
        public String modelVersion() {
            return "shopping-advisor-api";
        }
    }

    private final FakeAdvisor advisor = new FakeAdvisor();
    private final BudgetRecommendationProvider fallback = mock(BudgetRecommendationProvider.class);
    private final CatalogService catalog = mock(CatalogService.class);
    private final ExplicitProfileService profiles = mock(ExplicitProfileService.class);
    private final Outcome filtered = new Outcome(
            "FALLBACK", "budget-filter-v2", false, null, List.of(new Result(offer("9", "90", "500000"), null, "lọc")));
    private AiRecommendationProvider provider;

    @BeforeEach
    void setUp() {
        provider = new AiRecommendationProvider(advisor, fallback, catalog, profiles);
        when(fallback.recommend(any())).thenReturn(filtered);
        when(catalog.categoryName("173")).thenReturn("Laptop");
        when(catalog.productIdsByGold(anyCollection())).thenReturn(Map.of(GOLD_A, "101", GOLD_B, "102"));
        when(catalog.offerIdsByGold(anyCollection())).thenReturn(Map.of(LISTING_A2, "1002"));
    }

    private static Offer offer(String id, String productId, String price) {
        return new Offer(
                id, productId, "15", "CellphoneS", new BigDecimal(price), null, "IN_STOCK", null, null, true, false);
    }

    private static SuggestedProduct pick(String gold, String listing, String reason, List<String> limits) {
        return new SuggestedProduct("Laptop", "A", null, null, List.of(), reason, limits, gold, listing, null, null);
    }

    private static Input input(UUID user, String category, String budget, String needs, Map<String, String> prefs) {
        return new Input(user, category, budget == null ? null : new BigDecimal(budget), needs, prefs);
    }

    @Test
    void aiPicksBecomeWebOffersInAiOrderKeepingTheListingTheAiNamed() {
        advisor.reply = new ChatProvider.Reply(
                """
                Dưới đây là **2 mẫu** laptop trong tầm ngân sách:

                1. **Laptop A**
                - Nhẹ

                Bạn ưu tiên máy nhẹ hay màn hình lớn?""",
                List.of(),
                new AssistantDetails(
                        "recommended",
                        List.of(),
                        List.of(
                                pick(GOLD_B, null, "Pin tốt", List.of()),
                                pick(GOLD_A, LISTING_A2, "Nhẹ, đủ RAM", List.of("Chưa rõ pin", " ")),
                                pick("d".repeat(64), null, "Không có trên web", List.of()))));
        when(catalog.buyableOffers(List.of("102", "101"), new BigDecimal("20000000")))
                .thenReturn(Map.of(
                        "101", List.of(offer("1001", "101", "15000000"), offer("1002", "101", "15500000")),
                        "102", List.of(offer("2001", "102", "18000000"))));
        when(profiles.completed(USER)).thenReturn(true);

        Outcome outcome = provider.recommend(
                input(USER, "173", "20000000", "  sinh viên, pin lâu ", Map.of("brand", " Dell ", "ram", "16GB")));

        assertThat(advisor.subject).isEqualTo(USER);
        assertThat(advisor.questions)
                .containsExactly(
                        "Gợi ý giúp tôi sản phẩm nên mua. Danh mục: Laptop. Hãng: Dell. RAM: 16GB. Ngân sách tối đa: 20.000.000 ₫. Nhu cầu: sinh viên, pin lâu");
        assertThat(outcome.status()).isEqualTo("SUCCESS");
        assertThat(outcome.modelVersion()).isEqualTo("shopping-advisor-api");
        assertThat(outcome.personalized()).isTrue();
        assertThat(outcome.results()).extracting(r -> r.offer().id()).containsExactly("2001", "1002");
        assertThat(outcome.results().get(0).reason()).isEqualTo("Pin tốt.");
        assertThat(outcome.results().get(1).reason()).isEqualTo("Nhẹ, đủ RAM. Lưu ý: Chưa rõ pin.");
        assertThat(outcome.note())
                .isEqualTo(
                        "Dưới đây là 2 mẫu laptop trong tầm ngân sách. Trợ lý hỏi thêm: “Bạn ưu tiên máy nhẹ hay màn hình lớn?”");
    }

    @Test
    void guestsAndUsersWithoutSurveyAreNotPersonalized() {
        advisor.reply = new ChatProvider.Reply(
                "Có 1 mẫu.",
                List.of(),
                new AssistantDetails("recommended", List.of(), List.of(pick(GOLD_A, null, null, List.of()))));
        when(catalog.buyableOffers(List.of("101"), null))
                .thenReturn(Map.of("101", List.of(offer("1001", "101", "9000000"))));

        Outcome guest = provider.recommend(input(null, null, null, "laptop", Map.of()));
        assertThat(guest.personalized()).isFalse();
        assertThat(guest.results().get(0).reason()).isEqualTo("Trợ lý AI chọn theo nhu cầu của bạn.");
        assertThat(advisor.questions.get(0)).isEqualTo("Gợi ý giúp tôi sản phẩm nên mua. Nhu cầu: laptop");

        when(profiles.completed(USER)).thenReturn(false);
        assertThat(provider.recommend(input(USER, null, null, "laptop", Map.of()))
                        .personalized())
                .isFalse();
    }

    @Test
    void aiFailureFallsBackToTheFilterWithAnExplanation() {
        advisor.failure = new ApiException(HttpStatus.BAD_GATEWAY, "AI lỗi");

        Outcome outcome = provider.recommend(input(USER, "173", "20000000", null, Map.of()));

        assertThat(outcome.status()).isEqualTo("FALLBACK");
        assertThat(outcome.results()).isEqualTo(filtered.results());
        assertThat(outcome.note()).isEqualTo(AiRecommendationProvider.UNAVAILABLE);
    }

    @Test
    void clarificationOrUnmatchedPicksFallBackAndRelayTheQuestion() {
        advisor.reply = new ChatProvider.Reply(
                "Mình cần thêm thông tin.\n\nBạn dùng máy để làm gì?",
                List.of(),
                new AssistantDetails("clarification_needed", List.of(), List.of()));
        Outcome asked = provider.recommend(input(USER, null, "20000000", "máy tốt", Map.of()));
        assertThat(asked.status()).isEqualTo("FALLBACK");
        assertThat(asked.note()).contains("“Bạn dùng máy để làm gì?”").contains("ô Nhu cầu");

        advisor.reply = new ChatProvider.Reply(
                "Có 1 mẫu.",
                List.of(),
                new AssistantDetails("recommended", List.of(), List.of(pick(GOLD_A, null, "x", List.of()))));
        when(catalog.buyableOffers(List.of("101"), new BigDecimal("20000000"))).thenReturn(Map.of());
        Outcome outOfBudget = provider.recommend(input(USER, null, "20000000", "máy tốt", Map.of()));
        assertThat(outOfBudget.status()).isEqualTo("FALLBACK");
        assertThat(outOfBudget.note()).isEqualTo(AiRecommendationProvider.NOTHING_FOUND);
    }

    @Test
    void invalidFiltersFailBeforeCallingTheAiAndZeroBudgetSkipsIt() {
        when(fallback.recommend(any())).thenThrow(ApiException.invalid("RAM và ổ cứng ghi theo dạng 16GB hoặc 1TB."));
        assertThatThrownBy(() -> provider.recommend(input(USER, null, null, null, Map.of("ram", "%"))))
                .isInstanceOf(ApiException.class);
        assertThat(advisor.questions).isEmpty();

        doReturn(filtered).when(fallback).recommend(any());
        assertThat(provider.recommend(input(USER, null, "0", null, Map.of()))).isEqualTo(filtered);
        assertThat(advisor.questions).isEmpty();
    }

    @Test
    void introSkipsListsAndFollowUpNeedsAQuestionMark() {
        assertThat(AiRecommendationProvider.intro("1. **A**\n- x")).isNull();
        assertThat(AiRecommendationProvider.intro("Có `3` mẫu phù hợp")).isEqualTo("Có 3 mẫu phù hợp.");
        assertThat(AiRecommendationProvider.followUp("Có 3 mẫu.\n\nChúc bạn chọn được máy ưng ý."))
                .isNull();
        assertThat(AiRecommendationProvider.followUp("Có 3 mẫu.\n**Bạn cần pin lâu?**"))
                .isEqualTo("Bạn cần pin lâu?");
    }
}
