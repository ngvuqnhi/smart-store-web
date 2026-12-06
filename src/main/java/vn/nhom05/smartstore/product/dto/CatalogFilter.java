package vn.nhom05.smartstore.product.dto;

import java.math.BigDecimal;
import vn.nhom05.smartstore.common.ApiException;

public record CatalogFilter(
        String brand,
        Integer ram,
        Integer storage,
        String cpu,
        String gpu,
        String supplier,
        BigDecimal minPrice,
        BigDecimal maxPrice) {
    public static final CatalogFilter ALL = new CatalogFilter(null, null, null, null, null, null, null, null);

    public CatalogFilter {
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
