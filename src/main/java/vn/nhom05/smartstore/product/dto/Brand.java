package vn.nhom05.smartstore.product.dto;

/**
 * Thương hiệu đọc từ catalog. code: tên bỏ dấu, chữ thường, nối bằng gạch ngang ("lenovo", "hp"); name: cách viết gặp
 * nhiều nhất trong catalog; productCount: số model (cùng cách đếm với danh mục).
 */
public record Brand(String code, String name, long productCount) {}
