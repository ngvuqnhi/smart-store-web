package vn.nhom05.smartstore.product.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Trang chi tiết sản phẩm: các chào bán của mọi nhà bán, ảnh, thông số và mô tả.
 * descriptionHtml đã được làm sạch (chỉ còn thẻ định dạng an toàn), hiển thị bằng th:utext.
 * specsFrom: tên nhà bán có thông số được mượn khi sản phẩm này không có (cùng model); null nếu là thông số riêng.
 * topCategoryId/Name: danh mục lớn chứa danh mục của sản phẩm, dùng cho so sánh cùng danh mục.
 */
public record Product(
        String id,
        String name,
        String brand,
        String categoryId,
        String categoryName,
        String icon,
        String descriptionHtml,
        List<String> images,
        List<Spec> specs,
        String specsFrom,
        List<Offer> offers,
        String topCategoryId,
        String topCategoryName) {
    /** Chào bán rẻ nhất còn mua được; nếu không có thì rẻ nhất bất kỳ; không có chào bán nào thì một dòng trống. */
    @JsonProperty
    public Offer bestOffer() {
        return offers.stream().min(Offer.BEST).orElse(Offer.none(id));
    }

    /**
     * Chào bán của chính sản phẩm này (tin đăng của nhà bán đang xem; offers còn gồm các sản phẩm cùng model): mua được
     * trước, rồi rẻ trước. Sản phẩm không có chào bán riêng thì dùng bestOffer.
     */
    @JsonProperty
    public Offer ownOffer() {
        return offers.stream()
                .filter(o -> id.equals(o.productId()))
                .min(Offer.BEST)
                .orElseGet(this::bestOffer);
    }
}
