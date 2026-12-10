package vn.nhom05.smartstore.product.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import vn.nhom05.smartstore.common.Formats;

/**
 * Tìm kiếm tương đối có chịu lỗi gõ. Mỗi từ khóa phải có trong tên, hãng hoặc danh mục (không dấu, không phân biệt hoa
 * thường, chỉ cần là một phần của chữ). Từ không có ở đâu trong catalog thì thử các từ gần giống (sai 1 chữ với từ 4–6
 * ký tự, 2 chữ với từ dài hơn; đổi chỗ hai chữ liền nhau tính là 1). Từ có chữ số không sửa, để "16gb" không thành
 * "18gb".
 */
final class SearchMatcher {
    /** Ngăn giữa phần tên và phần hãng, danh mục trong chuỗi tìm kiếm của sản phẩm. */
    static final String NAME_END = " | ";

    private static final Pattern UNIT = Pattern.compile("(\\d)\\s+(gb|tb|mb|hz|inch|mah|mm|w|k)\\b");
    private static final Pattern TOKEN = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final int MAX_ALTERNATIVES = 12;

    /** Một từ khóa: các cách viết được chấp nhận và có phải đã sửa lỗi gõ không. */
    record Term(String word, List<String> alternatives, boolean corrected) {}

    private final Map<String, Integer> vocabulary;

    private SearchMatcher(Map<String, Integer> vocabulary) {
        this.vocabulary = vocabulary;
    }

    /** Từ điển dựng từ chuỗi tìm kiếm của mọi sản phẩm: mỗi từ từ 3 ký tự và số sản phẩm có từ đó. */
    static SearchMatcher of(List<String> texts) {
        Map<String, Integer> vocabulary = new HashMap<>();
        for (String text : texts)
            for (String token : Arrays.stream(tokens(text)).distinct().toList())
                if (token.length() >= 3) vocabulary.merge(token, 1, Integer::sum);
        return new SearchMatcher(Map.copyOf(vocabulary));
    }

    /** Chuỗi tìm kiếm của một sản phẩm: tên, rồi hãng và danh mục; "16 GB" viết liền thành "16gb". */
    static String text(String name, String rest) {
        return normalize(name) + NAME_END + normalize(rest);
    }

    static String normalize(String text) {
        return UNIT.matcher(Formats.normalize(Objects.toString(text, "")))
                .replaceAll("$1$2")
                .replaceAll("\\s+", " ")
                .trim();
    }

    List<Term> compile(String query) {
        List<Term> terms = new ArrayList<>();
        for (String word : normalize(query).split(" ")) {
            if (word.isEmpty()) continue;
            if (word.length() < 4 || word.chars().anyMatch(Character::isDigit) || known(word))
                terms.add(new Term(word, List.of(word), false));
            else {
                List<String> near = near(word);
                terms.add(near.isEmpty() ? new Term(word, List.of(word), false) : new Term(word, near, true));
            }
        }
        return terms;
    }

    static boolean matches(String text, List<Term> terms) {
        for (Term term : terms) if (term.alternatives().stream().noneMatch(text::contains)) return false;
        return true;
    }

    /**
     * Điểm khớp để xếp kết quả: trùng nguyên từ trong tên cao nhất, rồi đầu từ, rồi một phần từ; khớp ở hãng hay danh
     * mục thấp hơn; từ đã sửa lỗi gõ được nửa điểm. Tên chứa nguyên cụm từ khóa, hoặc mở đầu bằng từ khóa đầu tiên,
     * được cộng thêm.
     */
    static double score(String text, List<Term> terms, String phrase) {
        int end = text.indexOf(NAME_END);
        String name = end < 0 ? text : text.substring(0, end);
        String[] nameTokens = tokens(name);
        double total = 0;
        for (Term term : terms) {
            double best = 0;
            for (String alternative : term.alternatives()) {
                double points = 0;
                for (String token : nameTokens) {
                    if (token.equals(alternative)) points = Math.max(points, 4);
                    else if (token.startsWith(alternative)) points = Math.max(points, 3);
                }
                if (points == 0 && name.contains(alternative)) points = 2;
                if (points == 0 && text.contains(alternative)) points = 1;
                best = Math.max(best, points);
            }
            total += term.corrected() ? best / 2 : best;
        }
        if (terms.size() > 1 && !phrase.isEmpty() && name.contains(phrase)) total += 3;
        // Tên mở đầu bằng từ khóa thường là chính sản phẩm đó, không phải phụ kiện "cho ...".
        if (!terms.isEmpty() && terms.getFirst().alternatives().stream().anyMatch(name::startsWith)) total += 1;
        return total;
    }

    /**
     * Từ khóa sau khi sửa lỗi gõ (chọn từ gần nhất, phổ biến nhất), giữ nguyên các từ người dùng gõ đúng;
     * {@code null} khi không có từ nào phải sửa.
     */
    static String corrected(List<Term> terms, String query) {
        if (terms.stream().noneMatch(Term::corrected)) return null;
        String[] typed = Objects.toString(query, "").trim().split("\\s+");
        boolean sameWords = typed.length == terms.size();
        List<String> words = new ArrayList<>();
        for (int i = 0; i < terms.size(); i++) {
            Term t = terms.get(i);
            words.add(t.corrected() ? t.alternatives().getFirst() : sameWords ? typed[i] : t.word());
        }
        return String.join(" ", words);
    }

    private boolean known(String word) {
        if (vocabulary.containsKey(word)) return true;
        for (String token : vocabulary.keySet()) if (token.contains(word)) return true;
        return false;
    }

    private List<String> near(String word) {
        int max = word.length() >= 7 ? 2 : 1;
        record Candidate(String token, int distance, int count) {}
        List<Candidate> found = new ArrayList<>();
        for (var entry : vocabulary.entrySet()) {
            String token = entry.getKey();
            if (token.chars().anyMatch(Character::isDigit)) continue;
            int distance = Integer.MAX_VALUE;
            if (Math.abs(token.length() - word.length()) <= max) distance = distance(word, token, max);
            // Gõ dở và sai chữ: "smasu" vẫn gợi ý "samsung".
            if (distance > max && token.length() > word.length())
                distance = distance(word, token.substring(0, word.length()), max) + 1;
            if (distance <= max) found.add(new Candidate(token, distance, entry.getValue()));
        }
        return found.stream()
                .sorted(Comparator.comparingInt(Candidate::distance)
                        .thenComparing(Comparator.comparingInt(Candidate::count).reversed())
                        .thenComparing(Candidate::token))
                .limit(MAX_ALTERNATIVES)
                .map(Candidate::token)
                .toList();
    }

    private static String[] tokens(String text) {
        return Arrays.stream(TOKEN.split(text)).filter(t -> !t.isEmpty()).toArray(String[]::new);
    }

    /** Khoảng cách sửa chữ (thêm, bớt, thay, đổi chỗ hai chữ liền nhau); dừng sớm khi vượt {@code max}. */
    static int distance(String a, String b, int max) {
        int n = a.length();
        int m = b.length();
        if (Math.abs(n - m) > max) return max + 1;
        int[] previous2 = new int[m + 1];
        int[] previous = new int[m + 1];
        int[] current = new int[m + 1];
        for (int j = 0; j <= m; j++) previous[j] = j;
        for (int i = 1; i <= n; i++) {
            current[0] = i;
            int rowMin = current[0];
            for (int j = 1; j <= m; j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                int value = Math.min(Math.min(previous[j] + 1, current[j - 1] + 1), previous[j - 1] + cost);
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1))
                    value = Math.min(value, previous2[j - 2] + 1);
                current[j] = value;
                rowMin = Math.min(rowMin, value);
            }
            if (rowMin > max) return max + 1;
            int[] spare = previous2;
            previous2 = previous;
            previous = current;
            current = spare;
        }
        return previous[m];
    }
}
