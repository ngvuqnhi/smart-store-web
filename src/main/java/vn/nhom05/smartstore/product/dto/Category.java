package vn.nhom05.smartstore.product.dto;

/**
 * Danh mục đã đổi sang tên tiếng Việt. parentId null là nhóm lớn (cấp 0). id "none" là mục "Chưa phân loại".
 * productCount: số sản phẩm đang bán, kể cả của danh mục con khi là nhóm lớn.
 */
public record Category(String id, String code, String name, String icon, String parentId, long productCount) {}
