package vn.nhom05.smartstore.product.dto;

/** Một chào bán trong trang của nhà bán, kèm tên và ảnh sản phẩm. */
public record SupplierOffer(Offer offer, String productName, String imageUrl) {}
