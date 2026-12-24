package vn.nhom05.smartstore.product.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import vn.nhom05.smartstore.common.Formats;
import vn.nhom05.smartstore.product.service.CatalogIndex.Entry;

/** Gom tin của nhiều nhà bán thành model (một trang sản phẩm), dựa trên nhóm của pipeline rồi tách hoặc gom thêm. */
final class ModelGrouping {
    /** Mã nhóm do web tự tạo (âm, rất nhỏ) để không trùng mã nhóm của pipeline. */
    private static final long DUPLICATE_GROUPS = -1_000_000_000_000L;

    private ModelGrouping() {}

    /** Mã nhóm → các tin trong nhóm (từ 2 tin trở lên). */
    static Map<Long, List<Entry>> groups(List<Entry> products, List<List<Entry>> families) {
        Map<Long, List<Entry>> groups = pipelineGroups(products);
        long[] nextKey = {DUPLICATE_GROUPS};
        addDuplicates(products, groups, nextKey);
        if (!families.isEmpty()) separateVariants(groups, families, nextKey);
        addSameName(products, groups, nextKey);
        return groups;
    }

    /**
     * Gom thêm theo tên dòng máy ({@link NameMatching}) các tin pipeline chưa gom được, kể cả nối vào nhóm đã có. Chỉ
     * gom khi có từ hai nhà bán, cùng hãng, không khác mã máy, không lệch cấu hình, màn hình, kết nối; mỗi nhà bán chỉ
     * khác nhau ở màu hoặc máy trưng bày.
     */
    private static void addSameName(List<Entry> products, Map<Long, List<Entry>> groups, long[] nextKey) {
        // Tin có chung tên dòng máy hoặc chung mã máy nối thành một cụm; sau đó mới chia theo hãng, mã, cấu hình.
        NameMatching matching = NameMatching.of(products);
        Map<Long, Long> parent = new HashMap<>();
        Map<String, Long> owner = new HashMap<>();
        for (Entry e : products) {
            Set<String> keys = matching.keys(e);
            if (keys.isEmpty()) continue;
            parent.putIfAbsent(e.key(), e.key());
            for (String key : keys) {
                Long other = owner.putIfAbsent(key, e.key());
                if (other != null) parent.put(root(parent, e.key()), root(parent, other));
            }
        }
        Map<Long, List<Entry>> clusters = new LinkedHashMap<>();
        for (Entry e : products)
            if (parent.containsKey(e.key()))
                clusters.computeIfAbsent(root(parent, e.key()), r -> new ArrayList<>())
                        .add(e);
        Map<Long, Long> memberGroup = new HashMap<>();
        groups.forEach((key, group) -> group.forEach(m -> memberGroup.put(m.key(), key)));
        for (List<Entry> same : clusters.values()) {
            if (retailers(same) < 2) continue;
            for (List<Entry> compatible : matching.compatible(same))
                for (List<Entry> part : ProductConfig.partition(compatible, Entry::config)) {
                    Set<Long> involved = new LinkedHashSet<>();
                    List<Entry> merged = new ArrayList<>();
                    Set<Long> seen = new HashSet<>();
                    for (Entry e : part) {
                        Long group = memberGroup.get(e.key());
                        if (group == null) {
                            if (seen.add(e.key())) merged.add(e);
                        } else if (involved.add(group))
                            for (Entry m : groups.get(group)) if (seen.add(m.key())) merged.add(m);
                    }
                    int units = involved.size()
                            + (int) part.stream()
                                    .filter(e -> !memberGroup.containsKey(e.key()))
                                    .count();
                    if (units < 2 || retailers(merged) < 2) continue;
                    if (!matching.oneProductPerRetailer(merged) || mixesScreenOrNetwork(merged)) continue;
                    if (conflicting(merged)) continue;
                    involved.forEach(groups::remove);
                    long key = involved.isEmpty()
                            ? --nextKey[0]
                            : involved.iterator().next();
                    groups.put(key, merged);
                    merged.forEach(m -> memberGroup.put(m.key(), key));
                }
        }
    }

    private static long root(Map<Long, Long> parent, long key) {
        long r = key;
        while (parent.get(r) != r) r = parent.get(r);
        return r;
    }

    private static boolean conflicting(List<Entry> members) {
        return members.stream()
                .anyMatch(a -> members.stream().anyMatch(b -> a.config().conflictsWith(b.config())));
    }

    private static long retailers(List<Entry> members) {
        return members.stream()
                .flatMapToLong(m -> Arrays.stream(m.retailerKeys()))
                .distinct()
                .count();
    }

    /** Nhóm của pipeline, tách khi cấu hình mâu thuẫn; nhóm lẫn nhiều máy thì chỉ giữ các tin trùng mã máy. */
    private static Map<Long, List<Entry>> pipelineGroups(List<Entry> products) {
        Map<Long, List<Entry>> byGroup =
                products.stream().filter(e -> e.groupKey() != null).collect(Collectors.groupingBy(Entry::groupKey));
        Map<Long, List<Entry>> groups = new HashMap<>();
        byGroup.forEach((group, members) -> {
            if (members.size() < 2) return;
            List<List<Entry>> parts = ProductConfig.partition(members, Entry::config);
            int[] next = {0};
            for (List<Entry> part : parts) {
                if (part.size() < 2) continue;
                if (oneModelPerRetailer(part) && !mixesScreenOrNetwork(part)) {
                    groups.put(parts.size() == 1 ? group : -(group * 1000 + ++next[0]), part);
                    continue;
                }
                for (List<Entry> model : sameModelCode(part))
                    if (model.size() > 1 && oneModelPerRetailer(model)) groups.put(-(group * 1000 + ++next[0]), model);
            }
        });
        return groups;
    }

    /** Chia nhóm theo mã máy trong tên; các tin trùng tên ở cùng nhà bán luôn đi cùng nhau. */
    private static List<List<Entry>> sameModelCode(List<Entry> part) {
        Map<String, List<Entry>> duplicates = part.stream()
                .collect(
                        Collectors.groupingBy(ModelGrouping::listingIdentity, LinkedHashMap::new, Collectors.toList()));
        Map<Long, List<Entry>> byRepresentative = new HashMap<>();
        duplicates.values().forEach(same -> byRepresentative.put(same.getFirst().key(), same));
        List<List<Long>> models = ModelCodes.sameModel(duplicates.values().stream()
                .map(List::getFirst)
                .map(m -> new ModelCodes.Item(m.key(), m.name(), m.retailerKeys()))
                .toList());
        return models.stream()
                .map(keys -> keys.stream()
                        .flatMap(key -> byRepresentative.get(key).stream())
                        .toList())
                .toList();
    }

    /** Tin chưa thuộc nhóm nào nhưng trùng tên ở cùng các nhà bán (đăng lại) thì gom chung, tách theo cấu hình. */
    private static void addDuplicates(List<Entry> products, Map<Long, List<Entry>> groups, long[] nextKey) {
        Set<Long> grouped = memberKeys(groups);
        Map<String, List<Entry>> same = products.stream()
                .filter(e -> !grouped.contains(e.key()))
                .collect(
                        Collectors.groupingBy(ModelGrouping::listingIdentity, LinkedHashMap::new, Collectors.toList()));
        for (List<Entry> listings : same.values()) {
            if (listings.size() < 2) continue;
            for (List<Entry> part : ProductConfig.partition(listings, Entry::config))
                if (part.size() > 1) groups.put(--nextKey[0], part);
        }
    }

    /**
     * Tin của dòng máy có nhiều phiên bản chỉ ở lại nhóm khi cả nhóm cùng dung lượng, CPU, GPU, màn hình, kết nối (tin
     * không ghi màu đi với mọi màu); tin bị tách ra ghép vào nhóm cùng cấu hình.
     */
    private static void separateVariants(Map<Long, List<Entry>> groups, List<List<Entry>> families, long[] nextKey) {
        Set<Long> inFamily =
                families.stream().flatMap(List::stream).map(Entry::key).collect(Collectors.toSet());
        groups.replaceAll((key, group) -> group.stream()
                .filter(e -> !inFamily.contains(e.key()) || sameVariant(e, group))
                .toList());
        groups.values().removeIf(group -> group.size() < 2);
        Map<Long, Long> memberGroup = new HashMap<>();
        groups.forEach((key, group) -> group.forEach(m -> memberGroup.put(m.key(), key)));
        for (List<Entry> family : families) {
            for (List<Entry> variant : family.stream()
                    .collect(Collectors.groupingBy(Entry::config))
                    .values()) {
                List<Entry> loose = variant.stream()
                        .filter(m -> !memberGroup.containsKey(m.key()))
                        .toList();
                if (loose.isEmpty()) continue;
                Set<Long> existing = variant.stream()
                        .map(m -> memberGroup.get(m.key()))
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());
                if (existing.size() == 1) {
                    Long key = existing.iterator().next();
                    List<Entry> merged = new ArrayList<>(groups.get(key));
                    merged.addAll(loose);
                    groups.put(key, merged);
                } else if (existing.isEmpty() && loose.size() > 1) groups.put(--nextKey[0], loose);
            }
        }
    }

    private static Set<Long> memberKeys(Map<Long, List<Entry>> groups) {
        Set<Long> keys = new HashSet<>();
        groups.values().forEach(members -> members.forEach(m -> keys.add(m.key())));
        return keys;
    }

    /** Cùng các nhà bán và cùng tên (không dấu, gộp khoảng trắng): một tin đăng lặp lại. */
    private static String listingIdentity(Entry e) {
        return Arrays.toString(e.retailerKeys()) + "|"
                + Formats.normalize(e.name()).replaceAll("\\s+", " ").trim();
    }

    private static boolean oneModelPerRetailer(List<Entry> members) {
        Map<Long, Set<String>> names = new HashMap<>();
        for (Entry m : members)
            for (long retailer : m.retailerKeys())
                names.computeIfAbsent(retailer, r -> new HashSet<>()).add(listingIdentity(m));
        return names.values().stream().allMatch(same -> same.size() == 1);
    }

    private static boolean mixesScreenOrNetwork(List<Entry> members) {
        return members.stream()
                .anyMatch(a -> members.stream().anyMatch(b -> a.config().conflictsInScreenOrNetwork(b.config())));
    }

    private static boolean sameVariant(Entry e, List<Entry> group) {
        ProductConfig c = e.config();
        String gpu = ProductFamilies.gpu(e.name());
        return group.stream()
                .allMatch(m -> stated(c.ramGb(), m.config().ramGb())
                        && stated(c.storageGb(), m.config().storageGb())
                        && stated(c.cpu(), m.config().cpu())
                        && stated(gpu, ProductFamilies.gpu(m.name()))
                        && (m.config().color() == null
                                || stated(c.color(), m.config().color()))
                        && !c.conflictsInScreenOrNetwork(m.config()));
    }

    private static boolean stated(Object value, Object other) {
        return value == null || value.equals(other);
    }
}
