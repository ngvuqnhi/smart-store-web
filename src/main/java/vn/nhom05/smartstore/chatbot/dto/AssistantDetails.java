package vn.nhom05.smartstore.chatbot.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import vn.nhom05.smartstore.product.dto.Offer;
import vn.nhom05.smartstore.product.dto.ProductBrief;

/**
 * Phần đi kèm câu trả lời của trợ lý AI: các bước đã làm và sản phẩm được gợi ý. Lưu ở cột
 * {@code app.chat_messages.details} (V9), không gồm khoá Gold của AI. {@code status} là trạng thái AI trả về:
 * recommended, clarification_needed, no_match, insufficient_evidence, source_unavailable. {@code hiddenCount} chỉ có
 * lúc đọc tin nhắn: số sản phẩm AI gợi ý mà Smart Store không có (đã bỏ khỏi {@code products}), không lưu.
 */
public record AssistantDetails(
        String status,
        List<String> steps,
        List<SuggestedProduct> products,
        @JsonInclude(JsonInclude.Include.NON_DEFAULT) int hiddenCount) {
    public AssistantDetails {
        steps = steps == null ? List.of() : List.copyOf(steps);
        products = products == null ? List.of() : List.copyOf(products);
    }

    public AssistantDetails(String status, List<String> steps, List<SuggestedProduct> products) {
        this(status, steps, products, 0);
    }

    /** Gắn mã sản phẩm của web theo bảng gold_key → mã web; sản phẩm không tìm thấy giữ mã null. */
    public AssistantDetails withCatalogIds(Map<String, String> productIds) {
        return new AssistantDetails(
                status,
                steps,
                products.stream()
                        .map(p -> p.withProductId(p.aiProductId() == null ? null : productIds.get(p.aiProductId())))
                        .toList());
    }

    /**
     * Chỉ giữ sản phẩm đang có trên Smart Store và gắn dữ liệu của web ({@code briefs} theo mã sản phẩm web) vào từng
     * sản phẩm. Sản phẩm không khớp catalog hoặc đã ẩn vì hết nơi bán bị bỏ, chỉ đếm vào {@code hiddenCount}.
     */
    public AssistantDetails withStore(Map<String, ProductBrief> briefs) {
        List<SuggestedProduct> shown = new ArrayList<>();
        for (SuggestedProduct p : products) {
            ProductBrief brief = p.productId() == null ? null : briefs.get(p.productId());
            if (brief != null) shown.add(p.withStore(StoreView.of(brief)));
        }
        return new AssistantDetails(status, steps, shown, products.size() - shown.size());
    }

    /**
     * Sản phẩm AI gợi ý, lấy từ bảng có cấu trúc của AI chứ không đọc từ câu trả lời. {@code aiProductId} là khoá Gold
     * (sha256) của AI, chỉ dùng để tra {@code gold_key}, không lưu và không gửi xuống trình duyệt; {@code productId} là
     * mã sản phẩm của web. {@code name}…{@code specs} là dữ liệu AI trả về lúc tư vấn, chỉ dùng khi chưa đọc được catalog;
     * {@code store} là dữ liệu hiện tại của web, tra lúc đọc tin nhắn và không lưu vào database. Bỏ qua trường lạ khi đọc
     * lại tin đã lưu: tin lưu trước 24/12/2026 còn trường {@code offerId} (tin đăng AI chọn) nay không dùng.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SuggestedProduct(
            String name,
            String brand,
            BigDecimal price,
            String availability,
            List<String> specs,
            String reason,
            List<String> limitations,
            @JsonIgnore String aiProductId,
            String productId,
            @JsonInclude(JsonInclude.Include.NON_NULL) StoreView store) {
        public SuggestedProduct {
            specs = specs == null ? List.of() : List.copyOf(specs);
            limitations = limitations == null ? List.of() : List.copyOf(limitations);
        }

        public SuggestedProduct(
                String name,
                String brand,
                BigDecimal price,
                String availability,
                List<String> specs,
                String reason,
                List<String> limitations,
                String aiProductId) {
            this(name, brand, price, availability, specs, reason, limitations, aiProductId, null, null);
        }

        SuggestedProduct withProductId(String id) {
            return new SuggestedProduct(
                    name, brand, price, availability, specs, reason, limitations, aiProductId, id, null);
        }

        SuggestedProduct withStore(StoreView view) {
            return new SuggestedProduct(
                    name, brand, price, availability, specs, reason, limitations, aiProductId, productId, view);
        }
    }

    /**
     * Sản phẩm AI gợi ý theo dữ liệu hiện tại của web: tên, hãng, ảnh, cấu hình, số nơi bán như thẻ sản phẩm;
     * {@code bestOffer} là giá tốt nhất của sản phẩm, đúng như trang chi tiết (null khi chưa có giá).
     */
    public record StoreView(
            String productId,
            String name,
            String brand,
            String imageUrl,
            List<String> specs,
            int retailerCount,
            Offer bestOffer) {
        static StoreView of(ProductBrief brief) {
            var card = brief.card();
            Offer best = card.bestOffer() == null || card.bestOffer().id() == null ? null : card.bestOffer();
            return new StoreView(
                    card.id(), card.name(), card.brand(), card.imageUrl(), brief.specs(), card.retailerCount(), best);
        }
    }
}
