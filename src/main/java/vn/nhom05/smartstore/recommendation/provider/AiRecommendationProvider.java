package vn.nhom05.smartstore.recommendation.provider;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import vn.nhom05.smartstore.chatbot.dto.AssistantDetails.SuggestedProduct;
import vn.nhom05.smartstore.chatbot.provider.ChatProvider;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.common.Formats;
import vn.nhom05.smartstore.preference.service.ExplicitProfileService;
import vn.nhom05.smartstore.product.dto.Offer;
import vn.nhom05.smartstore.product.service.CatalogService;

/**
 * Đề xuất bằng Shopping Advisor API (cùng AI với khung chat): ghép các điều kiện trên form thành một câu hỏi, mở một
 * phiên AI riêng cho lần này (kèm mã tài khoản để AI đọc hồ sơ sở thích), rồi đổi sản phẩm AI chọn sang chào bán của
 * web qua {@code gold_key}. Chỉ giữ sản phẩm còn hàng trong ngân sách. AI lỗi, hết giờ chờ, hỏi lại hay không chọn được
 * sản phẩm nào thì trả kết quả của {@link BudgetRecommendationProvider} kèm một câu giải thích.
 */
@Component
@Primary
@ConditionalOnExpression("'${app.ai.base-url:}' != ''")
public class AiRecommendationProvider implements RecommendationProvider {
    private static final Logger log = LoggerFactory.getLogger(AiRecommendationProvider.class);
    /** Ràng buộc DB: status IN ('SUCCESS','FALLBACK','FAILED'); nguồn AI phân biệt bằng model_version. */
    public static final String STATUS = "SUCCESS";

    private static final int LIMIT = 10;
    private static final int NOTE_LIMIT = 400;
    static final String UNAVAILABLE =
            "Trợ lý AI chưa phản hồi kịp (có thể đang khởi động) nên dưới đây là gợi ý theo bộ lọc. Bạn thử lại sau ít phút để nhận gợi ý của AI.";
    static final String NOTHING_FOUND =
            "Trợ lý AI chưa chọn được sản phẩm còn hàng trong ngân sách nên dưới đây là gợi ý theo bộ lọc.";

    private final ChatProvider advisor;
    private final BudgetRecommendationProvider fallback;
    private final CatalogService catalog;
    private final ExplicitProfileService profiles;

    public AiRecommendationProvider(
            ChatProvider advisor,
            BudgetRecommendationProvider fallback,
            CatalogService catalog,
            ExplicitProfileService profiles) {
        this.advisor = advisor;
        this.fallback = fallback;
        this.catalog = catalog;
        this.profiles = profiles;
    }

    @Override
    public Outcome recommend(Input input) {
        // Chạy bộ lọc trước: vừa kiểm tra danh mục, hãng, RAM/ổ cứng (sai thì 400, không tốn lượt AI), vừa có sẵn kết
        // quả
        // dự phòng.
        Outcome filtered = fallback.recommend(input);
        if (input.maxBudget() != null && input.maxBudget().signum() == 0) return filtered;
        ChatProvider.Reply reply;
        try {
            reply = advisor.reply(input.subjectId(), null, question(input));
        } catch (ApiException e) {
            log.warn(
                    "Đề xuất AI không dùng được, chuyển sang bộ lọc: HTTP {}",
                    e.getStatusCode().value());
            return filtered.withNote(join(UNAVAILABLE, filtered.note()));
        }
        String status = reply.details() == null ? "" : reply.details().status();
        List<SuggestedProduct> picks =
                reply.details() == null ? List.of() : reply.details().products();
        List<Result> results = resolve(picks, input.maxBudget());
        String asked = followUp(reply.content());
        if (results.isEmpty()) {
            String why = "clarification_needed".equals(status) && asked != null
                    ? "Trợ lý AI cần bạn nói rõ hơn: “" + asked
                            + "” Ghi thêm vào ô Nhu cầu rồi tìm lại. Tạm thời đây là gợi ý theo bộ lọc."
                    : NOTHING_FOUND;
            return filtered.withNote(join(why, filtered.note()));
        }
        String note = intro(reply.content());
        if (asked != null) note = join(note, "Trợ lý hỏi thêm: “" + asked + "”");
        boolean personalized = input.subjectId() != null && profiles.completed(input.subjectId());
        return new Outcome(STATUS, advisor.modelVersion(), personalized, clip(note), results);
    }

    /** Câu hỏi gửi AI, chỉ gồm các điều kiện khách đã nhập. */
    String question(Input input) {
        StringBuilder text = new StringBuilder("Gợi ý giúp tôi sản phẩm nên mua.");
        String category = catalog.categoryName(input.categoryId());
        if (category != null) text.append(" Danh mục: ").append(category).append('.');
        Map<String, String> preferences = input.preferences();
        if (preferences.containsKey("brand"))
            text.append(" Hãng: ").append(preferences.get("brand").strip()).append('.');
        if (preferences.containsKey("ram"))
            text.append(" RAM: ").append(preferences.get("ram")).append('.');
        if (preferences.containsKey("storage"))
            text.append(" Ổ cứng/bộ nhớ trong: ")
                    .append(preferences.get("storage"))
                    .append('.');
        if (input.maxBudget() != null)
            text.append(" Ngân sách tối đa: ")
                    .append(Formats.money(input.maxBudget()))
                    .append('.');
        if (input.needsText() != null && !input.needsText().isBlank())
            text.append(" Nhu cầu: ").append(input.needsText().strip());
        return text.toString();
    }

    /** Sản phẩm AI chọn → chào bán của web còn hàng trong ngân sách; ưu tiên đúng tin đăng AI nhắc tới. */
    private List<Result> resolve(List<SuggestedProduct> picks, BigDecimal maxBudget) {
        if (picks.isEmpty()) return List.of();
        Map<String, String> productIds = catalog.productIdsByGold(
                picks.stream().map(SuggestedProduct::aiProductId).toList());
        Map<String, String> offerIds = catalog.offerIdsByGold(
                picks.stream().map(SuggestedProduct::aiListingId).toList());
        List<String> wanted = picks.stream()
                .map(p -> p.aiProductId() == null ? null : productIds.get(p.aiProductId()))
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<String, List<Offer>> offers = catalog.buyableOffers(wanted, maxBudget);
        List<Result> results = new ArrayList<>();
        Set<String> used = new LinkedHashSet<>();
        for (SuggestedProduct pick : picks) {
            String productId = pick.aiProductId() == null ? null : productIds.get(pick.aiProductId());
            List<Offer> choices = productId == null ? null : offers.get(productId);
            if (choices == null || choices.isEmpty() || !used.add(productId)) continue;
            String listing = pick.aiListingId() == null ? null : offerIds.get(pick.aiListingId());
            Offer chosen = choices.stream()
                    .filter(o -> o.id().equals(listing))
                    .findFirst()
                    .orElse(choices.get(0));
            results.add(new Result(chosen, null, reason(pick)));
            if (results.size() == LIMIT) break;
        }
        return results;
    }

    private static String reason(SuggestedProduct pick) {
        String reason = pick.reason() == null || pick.reason().isBlank()
                ? "Trợ lý AI chọn theo nhu cầu của bạn."
                : sentence(pick.reason());
        List<String> limits = pick.limitations().stream()
                .filter(l -> l != null && !l.isBlank())
                .map(String::strip)
                .toList();
        return limits.isEmpty() ? reason : reason + " Lưu ý: " + String.join("; ", limits) + ".";
    }

    /** Đoạn mở đầu câu trả lời của AI (trước danh sách sản phẩm), bỏ ký hiệu markdown. */
    static String intro(String answer) {
        if (answer == null) return null;
        String first = plain(answer.strip().split("\\n\\s*\\n", 2)[0]);
        if (first.isEmpty() || first.matches("^(\\d+\\.|[-*]).*")) return null;
        return sentence(first.replaceAll(":$", ""));
    }

    /** Câu hỏi lại ở cuối câu trả lời của AI (dòng cuối kết thúc bằng dấu "?"), nếu có. */
    static String followUp(String answer) {
        if (answer == null) return null;
        String[] lines = answer.strip().split("\\n");
        String last = plain(lines[lines.length - 1]);
        return last.endsWith("?") && last.length() <= 300 ? last : null;
    }

    private static String plain(String text) {
        return text.replace("**", "").replace("`", "").replaceAll("\\s+", " ").strip();
    }

    private static String sentence(String text) {
        String value = text.strip();
        return value.matches(".*[.!?…]$") ? value : value + ".";
    }

    private static String join(String first, String second) {
        if (first == null || first.isBlank()) return second;
        if (second == null || second.isBlank()) return first;
        return first + " " + second;
    }

    private static String clip(String note) {
        if (note == null || note.length() <= NOTE_LIMIT) return note;
        return note.substring(0, NOTE_LIMIT - 1).strip() + "…";
    }
}
