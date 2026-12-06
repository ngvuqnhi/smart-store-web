package vn.nhom05.smartstore.product.dto;

import java.util.List;

public record CatalogFacets(
        List<Brand> brands,
        List<Integer> ram,
        List<Integer> storage,
        List<String> cpus,
        List<String> gpus,
        List<Supplier> suppliers) {}
