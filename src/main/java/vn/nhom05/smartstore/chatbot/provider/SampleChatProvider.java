package vn.nhom05.smartstore.chatbot.provider;

import java.util.List;
import org.springframework.stereotype.Component;
import vn.nhom05.smartstore.common.Formats;
import vn.nhom05.smartstore.product.dto.Category;
import vn.nhom05.smartstore.product.dto.Product;
import vn.nhom05.smartstore.product.service.CatalogService;

/** Trả lời theo kịch bản: nhận ra danh mục trong câu hỏi thì gợi ý 3 sản phẩm rẻ nhất còn hàng. */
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
    public Reply reply(String message) {
        String text = Formats.normalize(message);
        String category = catalog.categories().stream()
                .map(Category::id)
                .filter(text::contains)
                .findFirst()
                .orElse("");
        List<String> ids = category.isEmpty()
                ? List.of()
                : catalog.search("", category, "price-asc", true).stream()
                        .limit(3)
                        .map(Product::id)
                        .toList();
        return new Reply(
                "Trả lời mẫu, chưa kết nối AI. Bạn có thể chọn cấu hình để so sánh giá, hoặc dùng trang Đề xuất để lọc theo ngân sách. Các thẻ dưới đây chỉ minh họa theo danh mục nhận diện được.",
                ids);
    }
}
