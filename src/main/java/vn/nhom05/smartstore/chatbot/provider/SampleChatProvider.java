package vn.nhom05.smartstore.chatbot.provider;

import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import vn.nhom05.smartstore.common.Formats;
import vn.nhom05.smartstore.product.dto.Category;
import vn.nhom05.smartstore.product.dto.ProductCard;
import vn.nhom05.smartstore.product.service.CatalogService;

@Component
public class SampleChatProvider implements ChatProvider {
    private final CatalogService catalog;

    public SampleChatProvider(CatalogService catalog) {
        this.catalog = catalog;
    }

    @Override
    public String modelVersion() {
        return "sample-script-v1";
    }

    @Override
    public Reply reply(UUID conversationId, String message) {
        String text = " " + words(message) + " ";
        String category = catalog.categories().stream()
                .filter(c -> c.code() != null && text.contains(" " + words(c.name()) + " "))
                .map(Category::id)
                .findFirst()
                .orElse("");
        List<String> ids = category.isEmpty()
                ? List.of()
                : catalog.page("", category, "price-asc", true, 0, 3).items().stream()
                        .map(ProductCard::id)
                        .toList();
        return new Reply(
                "Trả lời mẫu, chưa kết nối AI. Bạn có thể xem bảng so sánh giá giữa các nhà bán, hoặc dùng bộ lọc ở trang Sản phẩm để chọn theo khoảng giá. Các thẻ dưới đây chỉ minh họa theo danh mục nhận diện được.",
                ids);
    }

    private static String words(String text) {
        return Formats.normalize(text).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }
}
