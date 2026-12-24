package vn.nhom05.smartstore.product.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import vn.nhom05.smartstore.common.Formats;
import vn.nhom05.smartstore.product.dto.Brand;
import vn.nhom05.smartstore.product.service.CatalogIndex.Entry;

/**
 * Tên dòng máy để nhận ra cùng một sản phẩm ở các nhà bán khi pipeline chưa gom được (thiếu hãng, mã máy hoặc mỗi nhà
 * bán một danh mục). Bỏ chữ chỉ loại hàng ở đầu tên, hãng, đuôi "Chính hãng…", phần trong ngoặc, màu và chữ "Demo";
 * giữ dung lượng, chữ "cũ" và "nhập khẩu" vì đó là hàng khác.
 */
final class NameMatching {
    /** Chữ chỉ loại hàng các nhà bán ghi không đều ở đầu tên ("Điện thoại", "Laptop", "Màn hình"…). */
    private static final Pattern PRODUCT_TYPE = Pattern.compile(
            "^(?:dien thoai(?: di dong)?|smartphone|may tinh bang|laptop|may tinh xach tay|notebook|man hinh(?: may tinh)?"
                    + "|dong ho thong minh|smart tivi|google tivi|tivi|chuot(?: may tinh)?|ban phim(?: may tinh)?|tai nghe"
                    + "|loa|cpu|bo vi xu ly|mainboard|bo mach chu|card man hinh|vga|o cung|ram|may in|may chieu|router"
                    + "|bo phat wifi|webcam|thiet bi ghi hinh)\\s+");

    private static final Pattern CAPACITY = Pattern.compile("(?<![\\w.])(\\d{1,4})(gb|tb)\\b");
    private static final Pattern GENUINE = Pattern.compile("\\s*[-–]?\\s*\\bchinh hang\\b.*$");
    private static final Pattern BRACKETS = Pattern.compile("\\([^)]*\\)?|\\[[^\\]]*\\]?");
    private static final Pattern NOISE = Pattern.compile("\\b(?:vn/a|vna|demo|hang trung bay|trung bay|mau)\\b");
    /** Mã sau "dùng cho", "tương thích" là của máy khác (Synology RX1223RP "dùng cho RS2423RP+"). */
    private static final Pattern FOR_OTHER =
            Pattern.compile("\\b(?:dung cho|danh cho|tuong thich|cho may|compatible with|for)\\b");

    private static final Pattern IMPORTED = Pattern.compile("\\bnhap khau\\b");
    /** Hàng đã dùng: Phong Vũ ghi "Đã sử dụng", nhà bán khác ghi "Đã qua sử dụng", "Cũ đẹp", "Like new"… */
    private static final Pattern USED = Pattern.compile(
            "\\b(?:da qua su dung|da su dung|qua su dung|like ?new|hang cu|may cu|laptop cu|cu dep)\\b|\\(cu\\)"
                    + "|\\s-\\s*cu\\b");
    /** Bộ bán kèm (máy + thẻ nhớ, bàn phím + chuột) là hàng khác với máy bán lẻ. */
    private static final Pattern COMBO = Pattern.compile("\\bcombo\\b");
    /**
     * SKU Samsung (SM-A276BZBDXXV): phần đầu là mã máy (SM-A276B), phần sau là màu và vùng bán. Phong Vũ ghi mỗi màu một
     * SKU nên chỉ so mã máy; dung lượng vẫn phân biệt qua tên và cấu hình.
     */
    private static final Pattern SAMSUNG_SKU = Pattern.compile("(SM-[A-Z]\\d{3,4}[A-Z]?)[A-Z0-9]*");
    /** Mã có cỡ đứng đầu (tivi TCL 75C655, 65P79B; LG 27MR400): một chữ cái cũng đủ là mã, dùng để phân biệt máy. */
    private static final Pattern SIZE_CODE = Pattern.compile("\\d{2,3}[a-z]{1,4}\\d{2,4}[a-z0-9]*");

    private static final Pattern NOT_WORD = Pattern.compile("[^a-z0-9]+");
    /** Giá trị cột hãng không phải hãng (hàng khác, tên nhà bán). */
    private static final Set<String> NOT_BRANDS = Set.of("khac", "hang-khac", "phong-vu", "fpt", "no-brand", "oem");

    /** Mã các hãng có trong catalog (Brand.codeOf), để đọc hãng từ tên khi nhà bán không ghi. */
    private final Set<String> brands;

    NameMatching(Set<String> brands) {
        this.brands = brands;
    }

    static NameMatching of(List<Entry> products) {
        Set<String> brands = new HashSet<>();
        for (Entry e : products) {
            String brand = Brand.codeOf(e.brand());
            if (brand.length() >= 2 && !NOT_BRANDS.contains(brand)) brands.add(brand);
        }
        return new NameMatching(brands);
    }

    /** Hãng ghi trong dữ liệu; không ghi thì hãng có trong catalog xuất hiện sớm nhất trong tên. */
    String brandOf(Entry e) {
        String brand = Brand.codeOf(e.brand());
        if (!brand.isEmpty()) return brand;
        String[] words = Brand.codeOf(e.name()).split("-");
        for (int i = 0; i < words.length; i++)
            for (int n = 1; n <= 3 && i + n <= words.length; n++) {
                String candidate = String.join("-", Arrays.copyOfRange(words, i, i + n));
                if (brands.contains(candidate)) return candidate;
            }
        return "";
    }

    /** Khóa so khớp; {@code null} khi tên quá chung (không có số hoặc chỉ một từ) để không gộp nhầm. */
    String key(Entry e) {
        String name = e.compactName();
        int bar = name.indexOf('|');
        if (bar >= 0) name = name.substring(0, bar);
        name = GENUINE.matcher(name).replaceFirst("");
        List<String> capacities = new ArrayList<>();
        Matcher m = CAPACITY.matcher(e.compactName());
        while (m.find()) capacities.add(m.group(1) + m.group(2));
        name = BRACKETS.matcher(name).replaceAll(" ");
        name = CAPACITY.matcher(name).replaceAll(" ");
        String color = e.config().color();
        if (color != null) name = withoutLast(name, color);
        name = NOISE.matcher(name).replaceAll(" ");
        name = NOT_WORD.matcher(name).replaceAll(" ").trim();
        String brand = brandOf(e).replace('-', ' ');
        for (int i = 0; i < 2; i++) {
            name = PRODUCT_TYPE.matcher(name).replaceFirst("");
            if (!brand.isEmpty() && (name.equals(brand) || name.startsWith(brand + " ")))
                name = name.substring(brand.length()).trim();
        }
        if (name.split(" ").length < 2 || name.chars().noneMatch(Character::isDigit)) return null;
        return name + "|" + String.join("/", capacities) + kind(e);
    }

    /** Loại hàng khác với máy mới bán lẻ: nhập khẩu, đã dùng, bộ bán kèm. */
    private static String kind(Entry e) {
        String name = e.compactName();
        return (IMPORTED.matcher(name).find() ? "|nhap khau" : "")
                + (USED.matcher(name).find() ? "|cu" : "")
                + (COMBO.matcher(name).find() ? "|combo" : "");
    }

    /**
     * Các khóa để nhận ra cùng sản phẩm: tên dòng máy, và từng mã máy dài trong tên (SKU như D72BJPA, LS24HG320EEXXV)
     * vì nhà bán ghi tên rất khác nhau nhưng thường giữ mã.
     */
    Set<String> keys(Entry e) {
        Set<String> keys = new LinkedHashSet<>();
        String name = key(e);
        if (name != null) keys.add("name|" + name);
        String kind = kind(e);
        for (String code : codes(e)) if (transitions(code) >= 2) keys.add("code|" + code + kind);
        return keys;
    }

    /**
     * Mã máy trong tên (từ 6 ký tự). Mã có đoạn đầu ngắn do nhà bán thêm (15-FD2184TU, GA6H-CVHI3VN893SH,
     * GV-N5060WF2OC-8GD) thì lấy thêm phần sau; không cắt đoạn đầu dài vì đó thường là dòng máy hay chipset dùng chung
     * (A620AM-HVS và A620AM-B, UX3480QA-U1078W và UX3480KA-U1078W).
     */
    static Set<String> codes(Entry e) {
        Set<String> codes = new LinkedHashSet<>();
        String text = Formats.normalize(e.name());
        Matcher other = FOR_OTHER.matcher(text);
        if (other.find()) text = text.substring(0, other.start());
        for (String code : ModelCodes.of(text)) {
            Matcher samsung = SAMSUNG_SKU.matcher(code);
            if (samsung.matches()) {
                codes.add(samsung.group(1));
                continue;
            }
            if (code.length() >= 6) codes.add(code);
            int dash = code.indexOf('-');
            if (dash < 1 || dash > 4) continue;
            String rest = code.substring(dash + 1);
            if (rest.length() >= 6
                    && rest.chars().filter(Character::isLetter).count() >= 2
                    && rest.chars().filter(Character::isDigit).count() >= 2) codes.add(rest);
        }
        return codes;
    }

    /**
     * Số lần đổi giữa chữ và số trong mã: SKU thường xen kẽ nhiều lần (D72BJPA, 83KY001UVN); thông số chỉ đổi một lần
     * (AX3000, AC1200, 100MBPS) nên không dùng để nối hai tin.
     */
    static int transitions(String code) {
        int count = 0;
        int previous = 0;
        for (char c : code.toCharArray()) {
            int kind = Character.isLetter(c) ? 1 : Character.isDigit(c) ? 2 : 0;
            if (kind == 0) continue;
            if (previous != 0 && kind != previous) count++;
            previous = kind;
        }
        return count;
    }

    /** Mã để phân biệt máy: mã máy, mã có cỡ đứng đầu (75C655) và dãy số SKU từ 6 chữ số (Dell 71083617). */
    private static Set<String> identifying(Entry e) {
        Set<String> codes = new LinkedHashSet<>(codes(e));
        for (String word : NOT_WORD.split(e.compactName()))
            if ((word.length() >= 6 && word.chars().allMatch(Character::isDigit))
                    || (word.length() >= 5 && SIZE_CODE.matcher(word).matches()))
                codes.add(word.toUpperCase(Locale.ROOT));
        return codes;
    }

    /**
     * Hai tin là hai máy khác nhau khi mỗi tin có một mã tin kia không có (83KY001UVN và 83F500W9VN); mã nằm trong mã
     * kia (100QN80F trong QA100QN80FKXXV) coi là cùng.
     */
    static boolean differentCodes(Set<String> a, Set<String> b) {
        return extra(a, b) && extra(b, a);
    }

    /**
     * Cùng máy theo mã: không khác mã, và nếu chỉ một tin có thêm mã (SKU) thì mã chung phải đủ dài (từ 8 ký tự) mới
     * chắc là cùng SKU; mã ngắn như 15IPH11, DC14255 là cả một đời máy (Legion 5 và LOQ cùng 15IPH11).
     */
    static boolean sameCodes(Set<String> a, Set<String> b) {
        if (differentCodes(a, b)) return false;
        if (!extra(a, b) && !extra(b, a)) return true;
        return a.stream().anyMatch(x -> b.stream()
                .anyMatch(y -> (x.contains(y) || y.contains(x)) && Math.min(x.length(), y.length()) >= 8));
    }

    private static boolean extra(Set<String> a, Set<String> b) {
        return a.stream().anyMatch(x -> b.stream().noneMatch(y -> x.contains(y) || y.contains(x)));
    }

    /**
     * Chia các tin cùng tên theo hãng và mã máy: tin ghi hãng khác nhau, hay mã máy khác nhau, không đi chung; tin
     * không ghi chỉ đi theo khi cả nhóm chỉ có một hãng (một máy), để không phải đoán.
     */
    List<List<Entry>> compatible(List<Entry> same) {
        List<List<Entry>> byBrand = split(same, e -> {
            String brand = brandOf(e);
            return brand.isEmpty() ? Set.of() : Set.of(brand);
        });
        List<List<Entry>> parts = new ArrayList<>();
        for (List<Entry> part : byBrand) parts.addAll(byCodes(part));
        return parts;
    }

    private static List<List<Entry>> byCodes(List<Entry> items) {
        Map<Long, Set<String>> codes = new HashMap<>();
        for (Entry e : items) codes.put(e.key(), identifying(e));
        List<Entry> sorted = new ArrayList<>(items);
        sorted.sort(
                Comparator.comparingInt((Entry e) -> codes.get(e.key()).size()).reversed());
        List<List<Entry>> clusters = new ArrayList<>();
        List<Entry> unmarked = new ArrayList<>();
        for (Entry e : sorted) {
            Set<String> own = codes.get(e.key());
            if (own.isEmpty()) {
                unmarked.add(e);
                continue;
            }
            List<Entry> home = clusters.stream()
                    .filter(c -> c.stream().allMatch(m -> sameCodes(own, codes.get(m.key()))))
                    .findFirst()
                    .orElse(null);
            if (home == null) clusters.add(new ArrayList<>(List.of(e)));
            else home.add(e);
        }
        if (clusters.size() == 1) clusters.getFirst().addAll(unmarked);
        else if (!unmarked.isEmpty()) clusters.add(unmarked);
        return clusters;
    }

    private static List<List<Entry>> split(List<Entry> items, Function<Entry, Set<String>> marks) {
        Map<Long, Long> parent = new HashMap<>();
        Map<String, Long> owner = new HashMap<>();
        List<Entry> unmarked = new ArrayList<>();
        for (Entry e : items) {
            Set<String> values = marks.apply(e);
            if (values.isEmpty()) {
                unmarked.add(e);
                continue;
            }
            parent.putIfAbsent(e.key(), e.key());
            for (String value : values) {
                Long other = owner.putIfAbsent(value, e.key());
                if (other != null) parent.put(root(parent, e.key()), root(parent, other));
            }
        }
        Map<Long, List<Entry>> clusters = new LinkedHashMap<>();
        for (Entry e : items)
            if (parent.containsKey(e.key()))
                clusters.computeIfAbsent(root(parent, e.key()), r -> new ArrayList<>())
                        .add(e);
        if (clusters.isEmpty()) return List.of(unmarked);
        List<List<Entry>> result = new ArrayList<>(clusters.values());
        if (clusters.size() == 1) result.getFirst().addAll(unmarked);
        return result;
    }

    /**
     * Mỗi nhà bán chỉ có một máy: các tin khác tên của cùng nhà bán (máy mới và máy trưng bày tính riêng) phải cùng tên
     * dòng máy và không khác mã, tức chỉ khác phần ghi trong ngoặc như màu ("Cam vũ trụ", "Xanh đậm"). Trang chi tiết
     * hiện mỗi nhà bán một dòng nên các màu của cùng nhà bán đi chung được.
     */
    boolean oneProductPerRetailer(List<Entry> members) {
        Map<String, Map<String, Entry>> byRetailer = new HashMap<>();
        for (Entry m : members)
            for (long retailer : m.retailerKeys())
                byRetailer
                        .computeIfAbsent(retailer + "|" + m.displayUnit(), r -> new LinkedHashMap<>())
                        .putIfAbsent(m.compactName(), m);
        for (Map<String, Entry> listings : byRetailer.values()) {
            if (listings.size() < 2) continue;
            List<Entry> list = List.copyOf(listings.values());
            String name = key(list.getFirst());
            if (name == null) return false;
            for (Entry m : list)
                if (!name.equals(key(m)) || differentCodes(identifying(list.getFirst()), identifying(m))) return false;
        }
        return true;
    }

    private static String withoutLast(String name, String color) {
        Matcher m = Pattern.compile("\\b" + Pattern.quote(color) + "\\b").matcher(name);
        int start = -1;
        int end = -1;
        while (m.find()) {
            start = m.start();
            end = m.end();
        }
        return start < 0 ? name : name.substring(0, start) + " " + name.substring(end);
    }

    private static long root(Map<Long, Long> parent, long key) {
        long r = key;
        while (parent.get(r) != r) r = parent.get(r);
        return r;
    }
}
