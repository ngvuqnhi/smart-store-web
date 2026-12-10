package vn.nhom05.smartstore.product.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Entities;
import org.jsoup.safety.Safelist;
import vn.nhom05.smartstore.common.Formats;
import vn.nhom05.smartstore.product.dto.Spec;
import vn.nhom05.smartstore.product.repository.CatalogRepository.SpecRow;

/** Làm sạch mô tả sản phẩm của nhà bán: giữ thẻ HTML an toàn, bỏ dòng khuyến mãi, quảng cáo dịch vụ. */
final class ProductContent {
    private static final int MAX_IMAGES = 8;
    private static final int MAX_SPECS = 40;
    private static final int MAX_SPEC_VALUE = 300;

    private static final Safelist DESCRIPTION_TAGS =
            Safelist.none().addTags("p", "br", "ul", "ol", "li", "strong", "b", "em", "i", "h3", "h4");

    private static final Map<String, String> UNITS = Map.of("count", "", "pixel", "px");

    private static final Pattern CODE = Pattern.compile("[a-z0-9_]+");

    private static final Pattern BREAK = Pattern.compile("(?i)<br\\s*/?>|</li>|</p>");

    private static final String LINE_MARK = "\u0001";

    private static final Pattern NOISE = Pattern.compile("\\b(?:uu dai|khuyen mai|giam (?:gia|them|ngay|toi|den|\\d+)"
            + "|hot ?sale|flash ?sale|nhap ma|nhan ma|voucher|coupon|smember|tra gop|qua tang|phieu mua hang"
            + "|so luong co han|chi ap dung|ap dung (?:cung|kem)|khong ap dung|thanh toan (?:online|truc tiep|tai|qua)"
            + "|dang ky nhan tin|tu ngay \\d+|du kien (?:nhan|giao|ve)|ve hang|hang ve|giao hang|free ?ship"
            + "|mien phi (?:van chuyen|giao)|gia re|gia tot|gia chi|mua ngay|mua (?:hang )?tai|xem gia|dat mua"
            + "|tai day|xem chi tiet|^[\"“]?mua|^test$)\\b"
            + "|\\d{1,3}(?:[.,]\\d{3})+ ?(?:₫|(?:d|vnd|dong)\\b)");

    private static final Pattern SERVICE_TERMS = Pattern.compile("applecare|dieu kien dang ky|chi tiet dich vu");

    private static final Pattern SENTENCE_END = Pattern.compile("(?<=[.!?])\\s+(?=[\\p{Lu}\"“])");

    private static final Pattern BULLET = Pattern.compile("^(?:[-*+–]\\s+|•\\s*)+");

    private static final int MIN_DESCRIPTION = 20;

    private ProductContent() {}

    static String descriptionHtml(String raw, String productName) {
        if (raw == null || raw.isBlank()) return null;
        String html = raw.matches("(?s).*<[a-zA-Z/][^>]*>.*") ? cleanHtml(raw) : plainTextHtml(raw);
        if (html == null) return null;
        String text = Jsoup.parse(html).text().trim().replaceAll("^[\"“]+|[\"”]+$", "");
        if (text.length() < MIN_DESCRIPTION || Formats.normalize(text).equals(Formats.normalize(productName.trim())))
            return null;
        return html;
    }

    private static boolean noise(String text) {
        return NOISE.matcher(Formats.normalize(text.trim())).find()
                || !text.codePoints().anyMatch(Character::isLetterOrDigit);
    }

    private static String plainTextHtml(String raw) {
        List<String> kept = new ArrayList<>();
        for (String line : raw.trim().split("\\R")) {
            if (SERVICE_TERMS.matcher(Formats.normalize(line)).find()) break;
            List<String> sentences = new ArrayList<>();
            for (String sentence : SENTENCE_END.split(line.trim())) if (!noise(sentence)) sentences.add(sentence);
            String text = String.join(" ", sentences).trim();
            if (text.matches("^[\"“].*") && text.chars().filter(c -> c == '"').count() % 2 == 1)
                text = text.substring(1);
            if (!text.isBlank()) kept.add(text.trim());
        }
        StringBuilder html = new StringBuilder();
        boolean inList = false;
        for (String line : kept) {
            var bullet = BULLET.matcher(line);
            boolean item = bullet.find() && bullet.end() < line.length();
            if (item != inList) html.append(item ? "<ul>" : "</ul>");
            inList = item;
            String content = Entities.escape(item ? line.substring(bullet.end()) : line);
            html.append(item ? "<li>" : "<p>").append(content).append(item ? "</li>" : "</p>");
        }
        if (inList) html.append("</ul>");
        return html.isEmpty() ? null : html.toString();
    }

    private static String cleanHtml(String raw) {
        var document =
                Jsoup.parse(Jsoup.clean(raw, "", DESCRIPTION_TAGS, new Document.OutputSettings().prettyPrint(false)));
        document.outputSettings().prettyPrint(false);
        var body = document.body();
        boolean terms = false;
        for (var block : body.select("p, li, h3, h4")) {
            terms = terms
                    || SERVICE_TERMS.matcher(Formats.normalize(block.text())).find();
            if (terms || noise(block.text())) block.remove();
        }
        for (var list : body.select("li, ul, ol")) if (list.text().isBlank()) list.remove();
        String clean = body.html().trim();
        return Jsoup.parse(clean).text().isBlank() ? null : clean;
    }

    private static final Pattern CELLPHONES_ORIGINAL = Pattern.compile("^(https://cdn\\d*\\.cellphones\\.com\\.vn)/x/");

    static String thumbnail(String url) {
        return url == null ? null : CELLPHONES_ORIGINAL.matcher(url).replaceFirst("$1/358x/");
    }

    static List<String> images(String productImage, List<String> listingImages) {
        Set<String> urls = new LinkedHashSet<>();
        List<String> cells = new ArrayList<>();
        if (productImage != null) cells.add(productImage);
        cells.addAll(listingImages);
        for (String cell : cells)
            for (String part : cell.split("(?=https?://)")) {
                String url = part.trim().replaceAll("[\\s,;|]+$", "");
                if (url.matches("https?://\\S+") && !url.endsWith("/no_selection")) urls.add(url);
            }
        return urls.stream().limit(MAX_IMAGES).toList();
    }

    static List<Spec> specs(List<SpecRow> rows) {
        List<Spec> named = new ArrayList<>();
        List<SpecRow> coded = new ArrayList<>();
        for (SpecRow row : rows) {
            if (row.name() == null) continue;
            boolean code = row.attributeKey() == null
                    && CODE.matcher(row.name().trim()).matches();
            if (code) {
                if (SpecLabels.label(row.name().trim()) != null) coded.add(row);
            } else {
                Spec spec = spec(row, row.name().trim());
                if (spec != null) named.add(spec);
            }
        }
        coded.sort(Comparator.comparingInt(row -> SpecLabels.order(row.name().trim())));
        List<Spec> specs = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Spec spec : named) add(specs, seen, spec);
        for (SpecRow row : coded)
            add(specs, seen, spec(row, SpecLabels.label(row.name().trim())));
        return specs;
    }

    static List<String> lines(String value) {
        if (value == null) return List.of();
        String text = BREAK.matcher(value.replaceAll("\\r?\\n", LINE_MARK)).replaceAll(LINE_MARK);
        if (text.indexOf('<') >= 0 || text.indexOf('&') >= 0)
            text = Jsoup.parse(text).text();
        List<String> lines = new ArrayList<>();
        for (String part : text.split(LINE_MARK)) {
            String line = part.replaceAll("\\s+", " ").trim().replaceAll("^[-•*+]\\s*", "");
            if (!line.isEmpty() && line.length() <= MAX_SPEC_VALUE) lines.add(line);
        }
        return lines;
    }

    static String descriptionFromSpecs(List<SpecRow> rows) {
        for (String name : SpecLabels.DESCRIPTION_FALLBACK)
            for (SpecRow row : rows)
                if (name.equals(row.name())
                        && row.rawValue() != null
                        && !row.rawValue().isBlank()) return row.rawValue();
        return null;
    }

    private static void add(List<Spec> specs, Set<String> seen, Spec spec) {
        if (spec != null && specs.size() < MAX_SPECS && seen.add(Formats.normalize(spec.name()))) specs.add(spec);
    }

    private static Spec spec(SpecRow row, String name) {
        boolean normalized = row.attributeKey() != null;
        String value = normalized && row.normalizedValue() != null ? row.normalizedValue() : row.rawValue();
        if (value == null) value = row.normalizedValue();
        if (value == null || name.isEmpty()) return null;
        value = cleanValue(value);
        if (value.isEmpty()
                || value.length() > MAX_SPEC_VALUE
                || value.matches("(?i)^(https?://|www\\.).*")
                || value.matches("^[\\[{<].*")
                || value.matches("(?i)^/\\S+\\.(png|jpe?g|webp|gif|svg)$")
                || value.equalsIgnoreCase("null")
                || value.equalsIgnoreCase("no_selection")
                || value.equals("-")) return null;
        if (value.equalsIgnoreCase("true")) value = "Có";
        else if (value.equalsIgnoreCase("false")) value = "Không";
        if (normalized && row.unit() != null) {
            String unit = UNITS.getOrDefault(row.unit(), row.unit());
            if (!unit.isEmpty() && !value.toLowerCase(Locale.ROOT).endsWith(unit.toLowerCase(Locale.ROOT)))
                value = value + " " + unit;
        }
        return new Spec(name, value);
    }

    private static String cleanValue(String value) {
        String text = value;
        if (text.indexOf('<') >= 0 || text.indexOf('&') >= 0) {
            text = BREAK.matcher(text).replaceAll(LINE_MARK);
            text = Jsoup.parse(text).text();
        }
        text = text.replaceAll("\\s+", " ").trim();
        text = text.replaceAll(LINE_MARK + "\\s*[-•*+]\\s+", LINE_MARK);
        text = text.replaceAll("^[\\s" + LINE_MARK + "]+|[\\s" + LINE_MARK + "]+$", "");
        text = text.replaceAll("[\\s,]*" + LINE_MARK + "[\\s," + LINE_MARK + "]*", ", ");
        if (text.startsWith("- ")) text = text.substring(2).trim();
        return text;
    }
}
