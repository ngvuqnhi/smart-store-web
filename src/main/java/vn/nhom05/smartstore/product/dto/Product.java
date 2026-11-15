package vn.nhom05.smartstore.product.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Trang chi tiết sản phẩm: các chào bán của mọi nhà bán, ảnh, thông số và mô tả.
 * descriptionHtml đã được làm sạch (chỉ còn thẻ định dạng an toàn), hiển thị bằng th:utext.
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
        List<Offer> offers) {
    /** Chào bán rẻ nhất còn mua được; nếu không có thì rẻ nhất bất kỳ; không có chào bán nào thì một dòng trống. */
    @JsonProperty
    public Offer bestOffer() {
        return offers.stream()
                .filter(Offer::available)
                .min(Comparator.comparing(Offer::price))
                .orElseGet(() -> offers.stream()
                        .min(Comparator.comparing(Offer::price, Comparator.nullsLast(Comparator.naturalOrder())))
                        .orElse(Offer.none(id)));
    }

    public Optional<Offer> offerFor(String supplier) {
        return offers.stream().filter(o -> o.supplierId().equals(supplier)).findFirst();
    }
}
