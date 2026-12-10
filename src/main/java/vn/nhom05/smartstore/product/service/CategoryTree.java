package vn.nhom05.smartstore.product.service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import vn.nhom05.smartstore.common.CatalogLabels;
import vn.nhom05.smartstore.common.Formats;
import vn.nhom05.smartstore.product.dto.Category;
import vn.nhom05.smartstore.product.repository.CatalogRepository.CategoryRow;
import vn.nhom05.smartstore.product.service.CatalogIndex.Entry;

/**
 * Danh mục của catalog: các danh mục cùng tên hiển thị (ở nhiều nhà bán) gộp làm một, mang mã nhỏ nhất; chọn một danh
 * mục là gồm cả danh mục con. Số sản phẩm đếm theo model.
 */
record CategoryTree(Map<Long, Category> byKey, Map<Long, Set<Long>> coveredKeys, Map<String, Category> byCode) {

    static CategoryTree of(List<CategoryRow> rows, List<Entry> entries) {
        Map<Long, List<Long>> children = rows.stream()
                .filter(c -> c.parentKey() != null)
                .collect(Collectors.groupingBy(
                        CategoryRow::parentKey, Collectors.mapping(CategoryRow::key, Collectors.toList())));
        Map<String, List<CategoryRow>> byName = new LinkedHashMap<>();
        for (CategoryRow row : rows)
            byName.computeIfAbsent(
                            Formats.normalize(CatalogLabels.categoryName(row.code(), row.name())),
                            n -> new ArrayList<>())
                    .add(row);
        Map<Long, Long> canonical = new HashMap<>();
        for (List<CategoryRow> same : byName.values()) {
            long first = same.stream().mapToLong(CategoryRow::key).min().orElseThrow();
            for (CategoryRow row : same) canonical.put(row.key(), first);
        }
        Map<Long, List<Long>> members = new HashMap<>();
        canonical.forEach((key, first) ->
                members.computeIfAbsent(first, k -> new ArrayList<>()).add(key));

        Map<Long, Category> byKey = new HashMap<>();
        Map<Long, Set<Long>> coveredKeys = new HashMap<>();
        Map<String, Category> byCode = new HashMap<>();
        for (List<CategoryRow> same : byName.values()) {
            long first = canonical.get(same.getFirst().key());
            Set<Long> covered = covered(first, members, canonical, children);
            CategoryRow main =
                    same.stream().filter(row -> row.key() == first).findFirst().orElseThrow();
            Long parent = same.stream()
                    .map(CategoryRow::parentKey)
                    .filter(Objects::nonNull)
                    .findFirst()
                    .map(key -> canonical.getOrDefault(key, key))
                    .orElse(null);
            Category category = new Category(
                    Long.toString(first),
                    main.code(),
                    CatalogLabels.categoryName(main.code(), main.name()),
                    CatalogLabels.categoryIcon(main.code()),
                    parent == null ? null : Long.toString(parent),
                    modelsIn(entries, covered));
            for (CategoryRow row : same) {
                byKey.put(row.key(), category);
                coveredKeys.put(row.key(), covered);
                if (row.code() != null) byCode.put(row.code(), category);
            }
        }
        return new CategoryTree(byKey, coveredKeys, byCode);
    }

    /** Danh mục {@code first}, các danh mục cùng tên với nó và mọi danh mục con, cháu. */
    private static Set<Long> covered(
            long first, Map<Long, List<Long>> members, Map<Long, Long> canonical, Map<Long, List<Long>> children) {
        Set<Long> covered = new HashSet<>();
        var pending = new ArrayDeque<>(members.get(first));
        while (!pending.isEmpty()) {
            long key = pending.removeFirst();
            if (!covered.add(key)) continue;
            pending.addAll(members.getOrDefault(canonical.getOrDefault(key, key), List.of()));
            pending.addAll(children.getOrDefault(key, List.of()));
        }
        return Set.copyOf(covered);
    }

    private static long modelsIn(List<Entry> entries, Set<Long> categoryKeys) {
        Set<Long> groups = new HashSet<>();
        long count = 0;
        for (Entry e : entries) {
            if (e.categoryKey() == null || !categoryKeys.contains(e.categoryKey())) continue;
            if (e.groupKey() == null || groups.add(e.groupKey())) count++;
        }
        return count;
    }
}
