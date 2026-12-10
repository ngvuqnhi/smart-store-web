package vn.nhom05.smartstore.product.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import vn.nhom05.smartstore.common.Formats;
import vn.nhom05.smartstore.product.service.CatalogIndex.Entry;

/**
 * Gom các phiên bản của một dòng máy cho tới khi Gold có mã dòng máy: tên chỉ khác dung lượng, kích thước màn hình,
 * kết nối, cỡ mặt đồng hồ, màu, hoặc mã máy chỉ khác đuôi SKU.
 */
final class ProductFamilies {
    private static final Pattern CAPACITY = Pattern.compile("(?<![\\w.])(\\d{1,4})(gb|tb)\\b");
    private static final Pattern GPU_MEMORY = Pattern.compile(
            "((?:rtx|gtx|rx|quadro|arc)\\s*[a-z]*\\s*\\d{3,4}[a-z]*(?:\\s*(?:ti|super|xt))?)\\s*(\\d{1,2})gb");
    private static final Pattern GPU = Pattern.compile(
            "\\b(rtx|gtx|rx|quadro|arc)(?![a-z])\\s*([a-z]*\\s*\\d{3,4}[a-z]*(?:\\s*(?:ti|super|xt))?)\\b");
    private static final Pattern WORD = Pattern.compile("[a-z0-9]+");
    private static final Pattern SKU =
            Pattern.compile("(?<![\\w-])([a-z0-9]+(?:-[a-z0-9]+)*)-([a-z0-9]{4,})(?![\\w-])");
    private static final Pattern GPU_SUFFIX = Pattern.compile("(.*?\\d)(ti|super|xt)?");

    /** Một SKU của dòng máy: thẻ so giá của SKU đó, cấu hình gộp từ mọi tin trong thẻ, mã SKU. */
    record Version(List<Long> keys, ProductConfig config, String gpu, String code) {}

    record Sku(String line, String code) {}

    private static final Pattern UNIT = Pattern.compile("\\d+[a-z]+");

    private ProductFamilies() {}

    static String gpu(String name) {
        var m = GPU.matcher(SpecMatch.compact(name));
        return m.find() ? m.group(1) + " " + m.group(2).replaceAll("\\s+", "").replaceAll("(\\d)s$", "$1super") : null;
    }

    static String gpuLabel(String gpu) {
        if (gpu == null) return null;
        String[] parts = gpu.split(" ", 2);
        Matcher m = GPU_SUFFIX.matcher(parts[1]);
        if (!m.matches()) return gpu.toUpperCase(Locale.ROOT);
        String suffix = m.group(2) == null
                ? ""
                : switch (m.group(2)) {
                    case "ti" -> " Ti";
                    case "super" -> " Super";
                    default -> " XT";
                };
        return (parts[0].equals("arc") ? "Arc" : parts[0].toUpperCase(Locale.ROOT)) + " "
                + m.group(1).toUpperCase(Locale.ROOT) + suffix;
    }

    /** Mã máy dạng mã gốc + đuôi SKU (S503MER-514400060W, X1504MA-BQ1347W, PHN16-I31-74MN), tính từ tên hãng. */
    static Sku sku(Entry e) {
        if (e.brand() == null || e.brand().isBlank() || e.categoryKey() == null) return null;
        String name = e.compactName().replaceAll("[(|].*", "");
        Matcher brand = Pattern.compile(
                        "\\b" + Pattern.quote(Formats.normalize(e.brand()).trim()) + "\\b")
                .matcher(name);
        if (!brand.find()) return null;
        Matcher m = SKU.matcher(name.substring(brand.start()));
        StringBuilder line = new StringBuilder();
        String code = null;
        while (m.find()) {
            String base = m.group(1);
            String suffix = m.group(2);
            if (base.length() < 4 || !hasLetter(base) || !hasDigit(base) || !hasDigit(suffix)) continue;
            if (code != null) return null;
            code = suffix;
            m.appendReplacement(line, Matcher.quoteReplacement(base + "-{sku}"));
        }
        if (code == null) return null;
        m.appendTail(line);
        return new Sku(
                e.categoryKey() + "|"
                        + line.toString().replaceAll("[\\s/,]+", " ").trim(),
                code);
    }

    /** Các SKU cùng dòng máy theo từng sản phẩm; chỉ giữ SKU đọc được RAM và bộ nhớ, dòng có ít nhất hai cấu hình. */
    static Map<Long, List<Version>> skuFamilies(
            List<Entry> entries, Map<Long, Entry> byKey, Function<Long, List<Long>> sameModel) {
        Map<Long, List<Long>> cards = new LinkedHashMap<>();
        Map<Long, String> cardCode = new HashMap<>();
        Map<Long, String> cardLine = new HashMap<>();
        Map<String, String> parent = new HashMap<>();
        Set<Long> mixed = new HashSet<>();
        for (Entry e : entries) {
            Sku sku = sku(e);
            if (sku == null) continue;
            List<Long> keys = sameModel.apply(e.key());
            long card = Collections.min(keys);
            cards.putIfAbsent(card, keys);
            String code = cardCode.putIfAbsent(card, sku.code());
            if (code != null && !code.equals(sku.code())) mixed.add(card);
            parent.putIfAbsent(sku.line(), sku.line());
            String line = cardLine.putIfAbsent(card, sku.line());
            if (line != null) parent.put(root(parent, line), root(parent, sku.line()));
        }
        // Cùng mã SKU vẫn có thể khác RAM (nhà bán nâng cấp "– 32GB"), nên phiên bản là mã SKU + RAM + bộ nhớ.
        Map<String, Map<String, List<Long>>> lines = new LinkedHashMap<>();
        cards.forEach((card, keys) -> {
            if (mixed.contains(card)) return;
            ProductConfig config = keys.stream()
                    .map(k -> byKey.get(k).config())
                    .reduce(ProductConfig::merge)
                    .orElseThrow();
            if (config.ramGb() == null || config.storageGb() == null) return;
            lines.computeIfAbsent(root(parent, cardLine.get(card)), l -> new LinkedHashMap<>())
                    .computeIfAbsent(
                            cardCode.get(card) + "|" + config.ramGb() + "|" + config.storageGb(),
                            c -> new ArrayList<>())
                    .addAll(keys);
        });
        Map<Long, List<Version>> families = new HashMap<>();
        for (Map<String, List<Long>> codes : lines.values()) {
            List<Version> versions = new ArrayList<>();
            codes.forEach((version, keys) -> {
                ProductConfig config = keys.stream()
                        .map(k -> byKey.get(k).config())
                        .reduce(ProductConfig::merge)
                        .orElseThrow();
                String cpu = config.cpu() != null
                        ? config.cpu()
                        : single(
                                keys,
                                byKey,
                                e -> ProductConfig.cpuOf(e.filterSpecs().get("cpu")));
                String gpu = single(keys, byKey, e -> gpu(e.name()));
                if (gpu == null)
                    gpu = single(
                            keys,
                            byKey,
                            e -> e.filterSpecs().containsKey("gpu")
                                    ? gpu(e.filterSpecs().get("gpu"))
                                    : null);
                versions.add(new Version(
                        List.copyOf(keys),
                        new ProductConfig(
                                config.ramGb(), config.storageGb(), cpu, config.screenInch(), config.network()),
                        gpu,
                        version.substring(0, version.indexOf('|'))));
            });
            if (versions.stream()
                            .map(v -> Arrays.asList(
                                    v.config().cpu(),
                                    v.config().ramGb(),
                                    v.config().storageGb(),
                                    v.gpu()))
                            .distinct()
                            .count()
                    < 2) continue;
            versions.sort(Comparator.comparing(
                            (Version v) -> v.config().cpu(), Comparator.nullsFirst(Comparator.naturalOrder()))
                    .thenComparing(v -> v.config().ramGb())
                    .thenComparing(v -> v.config().storageGb())
                    .thenComparing(Version::gpu, Comparator.nullsFirst(Comparator.naturalOrder()))
                    .thenComparing(Version::code));
            List<Version> family = List.copyOf(versions);
            family.forEach(v -> v.keys().forEach(k -> families.put(k, family)));
        }
        return families;
    }

    /** Giá trị duy nhất đọc được từ các tin của một SKU; các tin ghi khác nhau thì bỏ trống. */
    private static String single(List<Long> keys, Map<Long, Entry> byKey, Function<Entry, String> value) {
        Set<String> values = keys.stream()
                .map(byKey::get)
                .map(value)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        return values.size() == 1 ? values.iterator().next() : null;
    }

    private static String root(Map<String, String> parent, String line) {
        String r = line;
        while (!parent.get(r).equals(r)) r = parent.get(r);
        return r;
    }

    private static boolean hasLetter(String text) {
        return text.chars().anyMatch(Character::isLetter);
    }

    private static boolean hasDigit(String text) {
        return text.chars().anyMatch(Character::isDigit);
    }

    static String signature(Entry e) {
        if (e.brand() == null || e.brand().isBlank() || e.categoryKey() == null) return null;
        ProductConfig c = e.config();
        ProductConfig named = ProductConfig.of(e.compactName(), Map.of());
        List<Integer> expected = Stream.of(named.ramGb(), named.storageGb())
                .filter(Objects::nonNull)
                .toList();
        if ((named.ramGb() != null && !named.ramGb().equals(c.ramGb()))
                || (named.storageGb() != null && !named.storageGb().equals(c.storageGb()))) return null;
        String name = GPU_MEMORY.matcher(e.compactName()).replaceAll("$1 vram=$2");
        var matcher = CAPACITY.matcher(name);
        List<Integer> values = new ArrayList<>();
        while (matcher.find())
            values.add(Integer.parseInt(matcher.group(1)) * (matcher.group(2).equals("tb") ? 1024 : 1));
        // Dung lượng trong tên đúng bằng RAM, bộ nhớ đã đọc, theo thứ tự; không xóa CPU, GPU, màu hay mã máy.
        if (!values.equals(expected)) return null;
        String identity = CAPACITY.matcher(name).replaceAll("{capacity}");
        if (named.screenInch() != null) identity = withoutScreen(identity, named.screenInch());
        if (named.network() != null)
            identity = ProductConfig.NETWORK.matcher(identity).replaceAll("{network}");
        if (named.caseMm() != null)
            identity = ProductConfig.CASE_SIZE.matcher(identity).replaceAll("{size}");
        if (named.color() != null) identity = withoutColor(identity, named.color());
        if (!identity.contains("{")) return null;
        identity = identity.replaceAll("[\\s/(),|]+", " ").trim();
        if (identity.replaceAll("\\{\\w+}", "").chars().noneMatch(Character::isDigit)) return null;
        return Formats.normalize(e.brand()).trim() + "|" + e.categoryKey() + "|" + identity;
    }

    /** Chỉ thay chỗ ghi màu cuối cùng: màu trùng chữ trong tên dòng máy (Corsair ... WHITE RGB) vẫn giữ. */
    private static String withoutColor(String name, String color) {
        Matcher m = Pattern.compile("(?:\\bmau\\s+)?\\b" + Pattern.quote(color) + "\\b")
                .matcher(name);
        int start = -1;
        int end = -1;
        while (m.find()) {
            start = m.start();
            end = m.end();
        }
        return start < 0 ? name : name.substring(0, start) + "{color}" + name.substring(end);
    }

    /** Số inch ghi trong tên và trong mã máy (P2422H, LS27..., 43QNED80) đều thay bằng chỗ trống. */
    private static String withoutScreen(String name, double inch) {
        String marked = ProductConfig.SCREEN.matcher(name).replaceAll("{inch}");
        if (inch < 10) return marked;
        Set<String> sizes = Stream.of(Math.floor(inch), Math.ceil(inch))
                .map(v -> Long.toString(v.longValue()))
                .collect(Collectors.toSet());
        Pattern inCode = Pattern.compile("(?<!\\d)(" + String.join("|", sizes) + ")(?=[a-z\\d])");
        Matcher word = WORD.matcher(marked);
        StringBuilder out = new StringBuilder();
        while (word.find()) {
            String token = word.group();
            boolean code = token.chars().anyMatch(Character::isLetter)
                    && token.chars().anyMatch(Character::isDigit)
                    && !UNIT.matcher(token).matches();
            String replaced = sizes.contains(token)
                    ? "{inch}"
                    : code ? inCode.matcher(token).replaceFirst("{inch}") : token;
            word.appendReplacement(out, Matcher.quoteReplacement(replaced));
        }
        word.appendTail(out);
        return out.toString();
    }

    static Function<ProductConfig, ProductConfig> variantKey(Collection<ProductConfig> configs) {
        boolean allRam = configs.stream().allMatch(c -> c.ramGb() != null);
        boolean allStorage = configs.stream().allMatch(c -> c.storageGb() != null);
        // Dung lượng giống nhau ở mọi phiên bản (tivi, màn hình cùng RAM) không cần ghi trên nút.
        boolean capacities = varies(configs, ProductConfig::ramGb) || varies(configs, ProductConfig::storageGb);
        boolean ram = allRam && capacities;
        boolean storage = allStorage && capacities;
        boolean screen = varies(configs, ProductConfig::screenInch);
        boolean network = varies(configs, ProductConfig::network);
        boolean size = varies(configs, ProductConfig::caseMm);
        boolean color = varies(configs, ProductConfig::color);
        return c -> new ProductConfig(
                ram ? c.ramGb() : null,
                storage ? c.storageGb() : null,
                null,
                screen ? c.screenInch() : null,
                network ? c.network() : null,
                size ? c.caseMm() : null,
                color ? c.color() : null);
    }

    private static boolean varies(Collection<ProductConfig> configs, Function<ProductConfig, Object> value) {
        return configs.stream().map(value).allMatch(Objects::nonNull)
                && configs.stream().map(value).distinct().count() > 1;
    }

    static List<List<Entry>> groups(List<Entry> entries) {
        Map<String, List<Entry>> groups = new LinkedHashMap<>();
        for (Entry e : entries) {
            String signature = signature(e);
            if (signature != null)
                groups.computeIfAbsent(signature, key -> new ArrayList<>()).add(e);
        }
        return groups.values().stream()
                .filter(group -> group.stream().map(Entry::config).distinct().count() > 1)
                .map(List::copyOf)
                .toList();
    }
}
