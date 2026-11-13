package vn.nhom05.smartstore.product.dto;

public record Category(String id, String name, String description, String iconUrl) {
    /** Tên icon SVG nội bộ dùng trong template. */
    public String icon() {
        return id;
    }
}
