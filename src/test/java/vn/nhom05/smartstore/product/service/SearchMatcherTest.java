package vn.nhom05.smartstore.product.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class SearchMatcherTest {
    private static final List<String> TEXTS = List.of(
            SearchMatcher.text("Samsung Galaxy S24 Ultra 12GB 256GB", "Samsung Điện thoại"),
            SearchMatcher.text("Laptop Dell Latitude 7420 i7 16 GB", "Dell Laptop"),
            SearchMatcher.text("Màn hình Samsung Odyssey G5 27 inch 144Hz", "Samsung Màn hình"),
            SearchMatcher.text("Ốp lưng cho Samsung Galaxy S24", "OEM Phụ kiện"),
            SearchMatcher.text("Laptop Asus Vivobook 15 8GB", "Asus Laptop"));
    private static final SearchMatcher MATCHER = SearchMatcher.of(TEXTS);

    @Test
    void unitsAreWrittenTogetherSoSpacingDoesNotMatter() {
        assertThat(SearchMatcher.normalize("RAM 16 GB, 27 Inch 144 Hz")).isEqualTo("ram 16gb, 27inch 144hz");
        assertThat(found("dell 16 gb")).containsExactly(1);
        assertThat(found("dell 16gb")).containsExactly(1);
    }

    @Test
    void wordsAreRelativeAndDiacriticsInsensitive() {
        assertThat(found("man hinh")).containsExactly(2);
        assertThat(found("LAPTOP")).containsExactlyInAnyOrder(1, 4);
        assertThat(found("sams odys")).containsExactly(2);
        assertThat(MATCHER.compile("samsung laptop")).noneMatch(SearchMatcher.Term::corrected);
    }

    @Test
    void typosInLongerWordsFindTheIntendedWord() {
        assertThat(found("samsumg")).containsExactlyInAnyOrder(0, 2, 3);
        assertThat(found("laptpo dell")).containsExactly(1);
        assertThat(found("latitdue")).containsExactly(1);
        assertThat(found("vivoboko")).containsExactly(4);
        assertThat(SearchMatcher.corrected(MATCHER.compile("Màn hình Samsumg"), "Màn hình Samsumg"))
                .isEqualTo("Màn hình samsung");
        assertThat(SearchMatcher.corrected(MATCHER.compile("Laptpo Dell"), "Laptpo Dell"))
                .isEqualTo("laptop Dell");
        assertThat(SearchMatcher.corrected(MATCHER.compile("laptop dell"), "laptop dell"))
                .isNull();
    }

    @Test
    void numbersShortWordsAndUnrelatedWordsAreNotGuessed() {
        assertThat(found("asis")).containsExactly(4);
        assertThat(found("xyz")).isEmpty();
        assertThat(found("lat")).containsExactly(1);
        assertThat(found("18gb")).isEmpty();
        assertThat(found("iphone")).isEmpty();
        assertThat(SearchMatcher.corrected(MATCHER.compile("iphone"), "iphone")).isNull();
    }

    @Test
    void closerMatchesScoreHigher() {
        var terms = MATCHER.compile("samsung galaxy s24");
        String phrase = SearchMatcher.normalize("samsung galaxy s24");
        assertThat(SearchMatcher.score(TEXTS.get(0), terms, phrase))
                .isGreaterThan(SearchMatcher.score(TEXTS.get(3), terms, phrase));
        var brand = MATCHER.compile("samsung");
        assertThat(SearchMatcher.score(TEXTS.get(0), brand, "samsung"))
                .isGreaterThan(
                        SearchMatcher.score(SearchMatcher.text("Ốp lưng S24", "Samsung Phụ kiện"), brand, "samsung"));
        var typo = MATCHER.compile("samsumg");
        assertThat(SearchMatcher.score(TEXTS.get(0), typo, "samsumg"))
                .isLessThan(SearchMatcher.score(TEXTS.get(0), brand, "samsung"));
    }

    @Test
    void editDistanceCountsSwapsAsOneAndStopsEarly() {
        assertThat(SearchMatcher.distance("laptpo", "laptop", 2)).isEqualTo(1);
        assertThat(SearchMatcher.distance("samsumg", "samsung", 2)).isEqualTo(1);
        assertThat(SearchMatcher.distance("abc", "xyz", 1)).isEqualTo(2);
        assertThat(SearchMatcher.distance("dell", "dell", 1)).isZero();
    }

    private static List<Integer> found(String query) {
        var terms = MATCHER.compile(query);
        return java.util.stream.IntStream.range(0, TEXTS.size())
                .filter(i -> SearchMatcher.matches(TEXTS.get(i), terms))
                .boxed()
                .toList();
    }
}
