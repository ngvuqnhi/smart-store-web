package vn.nhom05.smartstore.product.dto;

import java.util.List;

public record PageResult<T>(List<T> items, int page, int size, int total) {
    public int totalPages() {
        return size == 0 ? 0 : (total + size - 1) / size;
    }

    public boolean hasPrevious() {
        return page > 0;
    }

    public boolean hasNext() {
        return page + 1 < totalPages();
    }
}
