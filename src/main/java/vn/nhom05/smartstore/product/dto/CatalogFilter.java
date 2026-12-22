package vn.nhom05.smartstore.product.dto;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import vn.nhom05.smartstore.common.ApiException;

public record CatalogFilter(
        String brand,
        Integer ram,
        Integer storage,
        String cpu,
        String gpu,
        String supplier,
        BigDecimal minPrice,
        BigDecimal maxPrice,
        Map<String, String> traits) {
    /** Bộ lọc riêng của từng danh mục (loại sản phẩm, kích thước màn hình, độ phân giải…), đọc từ tham số cùng tên. */
    public static final Set<String> TRAIT_KEYS = Set.of(
            "type",
            "cpuLine",
            "screen",
            "resolution",
            "refresh",
            "panel",
            "network",
            "connection",
            "ramType",
            "chipset",
            "watt",
            "cooler",
            "formFactor",
            "wifi",
            "printTech",
            "vram",
            "watchSize");

    private static final Pattern TRAIT_VALUE = Pattern.compile("[\\p{L}\\p{N}.+\\- ]{1,40}");

    public static final CatalogFilter ALL = new CatalogFilter(null, null, null, null, null, null, null, null, null);

    public CatalogFilter {
        Map<String, String> picked = new LinkedHashMap<>();
        if (traits != null)
            traits.forEach((key, value) -> {
                if (!TRAIT_KEYS.contains(key) || value == null || value.isBlank()) return;
                if (!TRAIT_VALUE.matcher(value.trim()).matches())
                    throw ApiException.invalid("Giá trị bộ lọc không hợp lệ.");
                picked.put(key, value.trim());
            });
        traits = Map.copyOf(picked);
        brand = text(brand);
        cpu = text(cpu);
        gpu = text(gpu);
        supplier = text(supplier);
        if ((ram != null && (ram < 1 || ram > 4096)) || (storage != null && (storage < 1 || storage > 1048576)))
            throw ApiException.invalid("Dung lượng bộ nhớ không hợp lệ.");
        for (BigDecimal price : new BigDecimal[] {minPrice, maxPrice})
            if (price != null
                    && (price.signum() < 0
                            || price.stripTrailingZeros().scale() > 0
                            || price.compareTo(new BigDecimal("1000000000000")) > 0))
                throw ApiException.invalid("Giá phải là số nguyên từ 0 đến 1.000 tỷ đồng.");
        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0)
            throw ApiException.invalid("Giá tối thiểu không được lớn hơn giá tối đa.");
    }

    public CatalogFilter(
            String brand,
            Integer ram,
            Integer storage,
            String cpu,
            String gpu,
            String supplier,
            BigDecimal minPrice,
            BigDecimal maxPrice) {
        this(brand, ram, storage, cpu, gpu, supplier, minPrice, maxPrice, null);
    }

    /** Thêm bộ lọc riêng của danh mục từ tham số request; tham số khác bị bỏ qua. */
    public CatalogFilter withTraits(Map<String, String> params) {
        return new CatalogFilter(brand, ram, storage, cpu, gpu, supplier, minPrice, maxPrice, params);
    }

    /** Giá trị đang chọn của một bộ lọc theo tên tham số; chuỗi rỗng khi chưa chọn. */
    public String value(String key) {
        return switch (key) {
            case "brand" -> brand;
            case "supplier" -> supplier;
            case "cpu" -> cpu;
            case "gpu" -> gpu;
            case "ram" -> ram == null ? "" : ram.toString();
            case "storage" -> storage == null ? "" : storage.toString();
            default -> traits.getOrDefault(key, "");
        };
    }

    /** Bộ lọc như cũ nhưng bỏ chọn {@code key}: đếm số model của từng lựa chọn trong bộ lọc đó. */
    public CatalogFilter without(String key) {
        Map<String, String> otherTraits = new LinkedHashMap<>(traits);
        otherTraits.remove(key);
        return new CatalogFilter(
                key.equals("brand") ? null : brand,
                key.equals("ram") ? null : ram,
                key.equals("storage") ? null : storage,
                key.equals("cpu") ? null : cpu,
                key.equals("gpu") ? null : gpu,
                key.equals("supplier") ? null : supplier,
                minPrice,
                maxPrice,
                otherTraits);
    }

    public int activeCount() {
        int count = traits.size();
        for (String value : new String[] {brand, cpu, gpu, supplier}) if (!value.isEmpty()) count++;
        if (ram != null) count++;
        if (storage != null) count++;
        if (minPrice != null || maxPrice != null) count++;
        return count;
    }

    private static String text(String value) {
        if (value == null) return "";
        if (value.length() > 100) throw ApiException.invalid("Giá trị bộ lọc quá dài.");
        return value.trim();
    }

    public boolean acceptsPrice(BigDecimal price) {
        if (minPrice == null && maxPrice == null) return true;
        return price != null
                && (minPrice == null || price.compareTo(minPrice) >= 0)
                && (maxPrice == null || price.compareTo(maxPrice) <= 0);
    }
}
