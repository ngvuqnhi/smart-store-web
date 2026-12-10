package vn.nhom05.smartstore.product.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import vn.nhom05.smartstore.product.repository.CatalogRepository;
import vn.nhom05.smartstore.product.repository.CatalogRepository.CategoryRow;
import vn.nhom05.smartstore.product.repository.CatalogRepository.IndexRow;
import vn.nhom05.smartstore.product.repository.CatalogRepository.SpecValue;

class CatalogIndexTest {
    @Test
    void categoryFilterCoversAllDescendantsAndAliasesWithoutLooping() {
        CatalogRepository repository = mock(CatalogRepository.class);
        when(repository.categories())
                .thenReturn(List.of(
                        new CategoryRow(1, null, "computers", "Computers"),
                        new CategoryRow(2, 1L, "laptops", "Laptops"),
                        new CategoryRow(20, null, "laptop", "Laptops"),
                        new CategoryRow(3, 20L, "gaming", "Gaming laptops"),
                        new CategoryRow(4, 3L, "portable", "Portable gaming laptops")));
        var snapshot = new CatalogIndex(repository).get();
        assertThat(snapshot.coveredKeys(1)).containsExactlyInAnyOrder(1L, 2L, 20L, 3L, 4L);
        assertThat(snapshot.coveredKeys(2)).containsExactlyInAnyOrder(2L, 20L, 3L, 4L);

        when(repository.categories())
                .thenReturn(
                        List.of(new CategoryRow(1, 2L, "a", "Category A"), new CategoryRow(2, 1L, "b", "Category B")));
        assertThat(new CatalogIndex(repository).get().coveredKeys(1)).containsExactlyInAnyOrder(1L, 2L);
    }

    @Test
    void identicalListingNamesCannotMergeConflictingConfigurations() {
        CatalogRepository repository = mock(CatalogRepository.class);
        when(repository.indexRows()).thenReturn(List.of(row(1), row(2)));
        when(repository.filterSpecs(any()))
                .thenReturn(List.of(new SpecValue(1, "RAM", "8GB"), new SpecValue(2, "RAM", "16GB")));
        var snapshot = new CatalogIndex(repository).get();
        assertThat(snapshot.sameModel(1)).containsExactly(1L);
        assertThat(snapshot.sameModel(2)).containsExactly(2L);
    }

    @Test
    void theModelPriceComesFromNewUnitsWhenADisplayUnitIsCheaper() {
        CatalogRepository repository = mock(CatalogRepository.class);
        when(repository.indexRows())
                .thenReturn(List.of(
                        row(1, "Laptop X 16GB 512GB", "20000000", 1, 7L),
                        row(2, "Laptop X 16GB 512GB - Demo", "15000000", 2, 7L)));
        var snapshot = new CatalogIndex(repository).get();
        assertThat(snapshot.sameModel(1)).containsExactlyInAnyOrder(1L, 2L);
        assertThat(snapshot.byKey().get(1L).shownPrice()).isEqualByComparingTo("20000000");
        assertThat(snapshot.byKey().get(2L).displayUnit()).isTrue();
    }

    @Test
    void aModelWithOnlyDisplayUnitsStillShowsTheirPrice() {
        CatalogRepository repository = mock(CatalogRepository.class);
        when(repository.indexRows()).thenReturn(List.of(row(1, "Loa Tháp Samsung MX-T70 - Demo", "5000000", 1, null)));
        assertThat(new CatalogIndex(repository).get().byKey().get(1L).shownPrice())
                .isEqualByComparingTo("5000000");
    }

    private IndexRow row(long key, String name, String price, long retailer, Long group) {
        BigDecimal value = new BigDecimal(price);
        return new IndexRow(
                key,
                name,
                "Brand",
                null,
                null,
                value,
                value,
                value,
                1,
                true,
                Instant.EPOCH,
                new long[] {retailer},
                group);
    }

    private IndexRow row(long key) {
        return new IndexRow(
                key,
                "Laptop Same Name",
                "Brand",
                null,
                null,
                BigDecimal.TEN,
                BigDecimal.TEN,
                BigDecimal.TEN,
                1,
                true,
                Instant.EPOCH,
                new long[] {1},
                null);
    }
}
