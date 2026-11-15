package vn.nhom05.smartstore.product.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Entities;
import org.jsoup.safety.Safelist;
import vn.nhom05.smartstore.common.Formats;
import vn.nhom05.smartstore.product.dto.Spec;
import vn.nhom05.smartstore.product.repository.CatalogRepository.SpecRow;

/** Biến dữ liệu crawl (HTML, nhiều URL trong một ô, thông số thô) thành nội dung hiển thị gọn và an toàn. */
final class ProductContent {
    private static final int MAX_IMAGES = 8;
    private static final int MAX_SPECS = 40;
    private static final int MAX_SPEC_VALUE = 300;

    /** Chỉ giữ thẻ định dạng; bỏ link, ảnh, script, style và mọi thuộc tính. */
    private static final Safelist DESCRIPTION_TAGS =
            Safelist.none().addTags("p", "br", "ul", "ol", "li", "strong", "b", "em", "i", "h3", "h4");

    private static final Map<String, String> UNITS = Map.of("count", "", "pixel", "px");

    private ProductContent() {}

    /** Mô tả đã làm sạch để hiển thị bằng th:utext; null khi trống hoặc chỉ lặp lại tên sản phẩm. */
    static String descriptionHtml(String raw, String productName) {
        if (raw == null || raw.isBlank()) return null;
        String text = Jsoup.parse(raw).text().trim();
        if (text.isEmpty() || Formats.normalize(text).equals(Formats.normalize(productName.trim()))) return null;
        if (!raw.matches("(?s).*<[a-zA-Z/][^>]*>.*")) {
            StringBuilder html = new StringBuilder();
            for (String paragraph : raw.trim().split("\\R\\s*\\R?"))
                if (!paragraph.isBlank())
                    html.append("<p>").append(Entities.escape(paragraph.trim())).append("</p>");
            return html.toString();
        }
        String clean = Jsoup.clean(raw, DESCRIPTION_TAGS).trim();
        return Jsoup.parse(clean).text().isBlank() ? null : clean;
    }

    /** Ảnh sản phẩm trước, rồi ảnh các listing; tách ô chứa nhiều URL, bỏ trùng, chỉ nhận http(s). */
    static List<String> images(String productImage, List<String> listingImages) {
        Set<String> urls = new LinkedHashSet<>();
        List<String> cells = new ArrayList<>();
        if (productImage != null) cells.add(productImage);
        cells.addAll(listingImages);
        for (String cell : cells)
            for (String part : cell.split("(?=https?://)")) {
                String url = part.trim().replaceAll("[\\s,;|]+$", "");
                if (url.matches("https?://\\S+")) urls.add(url);
            }
        return urls.stream().limit(MAX_IMAGES).toList();
    }

    /** Thông số hiển thị: bỏ giá trị trống, URL, JSON/HTML và tên trùng; thêm đơn vị cho thông số đã chuẩn hóa. */
    static List<Spec> specs(List<SpecRow> rows) {
        List<Spec> specs = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (SpecRow row : rows) {
            boolean normalized = row.attributeKey() != null;
            String value = normalized && row.normalizedValue() != null ? row.normalizedValue() : row.rawValue();
            if (value == null) value = row.normalizedValue();
            if (value == null || row.name() == null) continue;
            value = value.trim();
            String name = row.name().trim();
            if (value.isEmpty()
                    || name.isEmpty()
                    || value.length() > MAX_SPEC_VALUE
                    || value.matches("(?i)^(https?://|www\\.).*")
                    || value.matches("^[\\[{<].*")
                    || value.equalsIgnoreCase("null")) continue;
            if (normalized && row.unit() != null) {
                String unit = UNITS.getOrDefault(row.unit(), row.unit());
                if (!unit.isEmpty() && !value.toLowerCase(Locale.ROOT).endsWith(unit.toLowerCase(Locale.ROOT)))
                    value = value + " " + unit;
            }
            if (seen.add(Formats.normalize(name))) specs.add(new Spec(name, value));
            if (specs.size() == MAX_SPECS) break;
        }
        return specs;
    }
}
