package vn.nhom05.smartstore.product.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import vn.nhom05.smartstore.product.repository.CatalogRepository.IndexRow;

class SiteImagesTest {
    private static IndexRow row(long key, String name, String image) {
        return new IndexRow(key, name, null, null, image, null, null, null, 1, true, null, new long[] {5}, null);
    }

    @Test
    void logoSharedByManyDifferentProductsIsNotAProductImage() {
        // Như FPT Shop trên dữ liệu thật: logo trang gắn cho 130 sản phẩm khác nhau.
        String logo = "https://cdn2.fptshop.com.vn/unsafe/360x0/small/logo_main.png";
        List<IndexRow> rows = new ArrayList<>(IntStream.range(0, 20)
                .mapToObj(i -> row(i, "Sản phẩm " + i, logo))
                .toList());
        // Ảnh chung của vài biến thể màu và của các tin trùng tên (máy trưng bày) vẫn là ảnh sản phẩm.
        String iphone = "https://cdn.example.com/iphone.jpg";
        for (String color : List.of("Đen", "Trắng", "Xanh"))
            rows.add(row(100 + rows.size(), "iPhone " + color, iphone));
        String monitor = "https://cdn.example.com/vy249hgr.jpg";
        for (int i = 0; i < 25; i++) rows.add(row(200 + i, "Màn hình ASUS VY249HGR", monitor));

        assertThat(CatalogIndex.siteImages(rows)).containsExactly(logo);
    }
}
