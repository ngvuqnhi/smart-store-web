package vn.nhom05.smartstore.product.dto;

import vn.nhom05.smartstore.common.Formats;

public record Brand(String code, String name, long productCount) {
    /** Mã hãng để so và lọc: "ASUS", "Asus " và "asus" cùng là "asus". */
    public static String codeOf(String brand) {
        if (brand == null) return "";
        return Formats.normalize(brand.trim()).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
    }
}
