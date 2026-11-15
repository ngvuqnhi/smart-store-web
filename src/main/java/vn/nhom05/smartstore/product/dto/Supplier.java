package vn.nhom05.smartstore.product.dto;

/** Nhà bán. code là retailer_name của pipeline (fptshop); website suy ra từ link sản phẩm đã crawl. */
public record Supplier(String id, String code, String name, String website, long listingCount) {}
