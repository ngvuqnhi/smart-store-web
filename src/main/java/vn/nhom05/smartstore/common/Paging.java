package vn.nhom05.smartstore.common;

/** Phân trang chung cho các danh sách của tài khoản: trang từ 0, mỗi trang 1–100 dòng. */
public final class Paging {
    public static final int MAX_SIZE = 100;

    private Paging() {}

    public static long offset(int page, int size) {
        if (page < 0 || page > 1_000_000 || size < 1 || size > MAX_SIZE)
            throw ApiException.invalid("Phân trang không hợp lệ.");
        return (long) page * size;
    }
}
