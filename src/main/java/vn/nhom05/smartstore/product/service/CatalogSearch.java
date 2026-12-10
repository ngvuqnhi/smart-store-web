package vn.nhom05.smartstore.product.service;

import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.springframework.stereotype.Component;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.common.CatalogLabels;
import vn.nhom05.smartstore.product.repository.CatalogRepository;
import vn.nhom05.smartstore.product.service.CatalogIndex.Entry;
import vn.nhom05.smartstore.product.service.CatalogIndex.Snapshot;

/** Lọc sản phẩm trong chỉ mục theo từ khóa và danh mục; xếp theo độ khớp với từ khóa. */
@Component
class CatalogSearch {
    static final int MAX_QUERY_LENGTH = 200;

    /** Từ khóa đã tách thành từng từ, kèm cách viết gần giống khi có từ gõ sai. */
    record Query(String text, List<SearchMatcher.Term> terms) {
        static final Query ALL = new Query("", List.of());

        boolean isEmpty() {
            return terms.isEmpty();
        }

        boolean matches(Entry e) {
            return SearchMatcher.matches(e.searchText(), terms);
        }

        /** Từ khóa sau khi sửa lỗi gõ; {@code null} khi không phải sửa. */
        String corrected() {
            return SearchMatcher.corrected(terms, text);
        }
    }

    /** Từ điển tìm kiếm gắn với một bản chỉ mục; dựng lại khi chỉ mục được nạp lại. */
    private record Vocabulary(Snapshot snapshot, SearchMatcher matcher) {}

    private final CatalogIndex index;
    private volatile Vocabulary vocabulary;

    CatalogSearch(CatalogIndex index) {
        this.index = index;
    }

    Query query(String text) {
        if (text.length() > MAX_QUERY_LENGTH)
            throw ApiException.invalid("Từ khóa tối đa " + MAX_QUERY_LENGTH + " ký tự.");
        return text.isBlank() ? Query.ALL : new Query(text, matcher().compile(text));
    }

    /** Sản phẩm khớp từ khóa, thuộc danh mục (kể cả danh mục con) và thỏa điều kiện thêm. */
    List<Entry> find(Query query, String category, Predicate<Entry> condition) {
        Snapshot s = index.get();
        Predicate<Entry> inCategory = inCategory(s, category);
        return s.entries().stream()
                .filter(inCategory)
                .filter(condition)
                .filter(query::matches)
                .toList();
    }

    /** Thứ tự theo độ khớp, cùng điểm thì theo {@code tieBreak}; {@code null} khi không có từ khóa. */
    static Comparator<Entry> relevance(Query query, List<Entry> candidates, Comparator<Entry> tieBreak) {
        if (query.isEmpty()) return null;
        String phrase = SearchMatcher.normalize(query.text());
        Map<Entry, Double> scores = new IdentityHashMap<>();
        for (Entry e : candidates) scores.put(e, SearchMatcher.score(e.searchText(), query.terms(), phrase));
        return Comparator.comparing((Entry e) -> scores.getOrDefault(e, 0.0), Comparator.reverseOrder())
                .thenComparing(tieBreak);
    }

    private SearchMatcher matcher() {
        Snapshot s = index.get();
        Vocabulary current = vocabulary;
        if (current == null || current.snapshot() != s) {
            current = new Vocabulary(
                    s,
                    SearchMatcher.of(s.entries().stream().map(Entry::searchText).toList()));
            vocabulary = current;
        }
        return current.matcher();
    }

    private static Predicate<Entry> inCategory(Snapshot s, String category) {
        if (category == null || category.isBlank()) return e -> true;
        if (category.equals(CatalogLabels.UNCATEGORIZED_ID)) return e -> e.categoryKey() == null;
        Long key = CatalogRepository.key(category);
        if (key == null) return e -> false;
        Set<Long> keys = s.coveredKeys(key);
        return e -> e.categoryKey() != null && keys.contains(e.categoryKey());
    }
}
