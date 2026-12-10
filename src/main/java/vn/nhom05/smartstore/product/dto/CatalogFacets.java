package vn.nhom05.smartstore.product.dto;

import java.util.List;

/**
 * Bộ lọc của danh mục đang xem. {@code profile} là tên nhóm bộ lọc (ví dụ "Màn hình"); {@code facets} theo thứ tự hiện
 * trên thanh lọc; {@code pricePresets} là các khoảng giá chọn nhanh hợp với danh mục.
 */
public record CatalogFacets(String profile, List<Facet> facets, List<PricePreset> pricePresets) {
    public record Facet(String key, String label, String allLabel, List<Option> options, boolean active) {}

    public record Option(String value, String label, long count, boolean selected) {}

    public record PricePreset(String label, Long min, Long max) {
        public String range() {
            return (min == null ? "0" : min.toString()) + "-" + (max == null ? "" : max.toString());
        }
    }
}
