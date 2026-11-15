package vn.nhom05.smartstore.product.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import vn.nhom05.smartstore.product.dto.Spec;
import vn.nhom05.smartstore.product.repository.CatalogRepository.SpecRow;

class ProductContentTest {
    @Test
    void descriptionKeepsFormattingButDropsScriptsLinksAndAttributes() {
        String html = ProductContent.descriptionHtml(
                "<p onclick=\"x()\" style=\"color:red\">Màn hình <b>27 inch</b></p>"
                        + "<script>alert(1)</script><a href=\"https://evil.example\">mua</a><img src=x onerror=y()>"
                        + "<ul><li>IPS</li></ul>",
                "Dell P2723D");
        assertThat(html)
                .contains("<p>Màn hình <b>27 inch</b></p>", "<ul>", "<li>IPS</li>", "mua")
                .doesNotContain("<script", "alert", "onclick", "style", "href", "<img", "onerror");
    }

    @Test
    void plainTextDescriptionBecomesEscapedParagraphs() {
        assertThat(ProductContent.descriptionHtml("Dòng 1 <3\n\nDòng 2", "Tên"))
                .isEqualTo("<p>Dòng 1 &lt;3</p><p>Dòng 2</p>");
    }

    @Test
    void descriptionThatOnlyRepeatsTheNameIsHidden() {
        assertThat(ProductContent.descriptionHtml("Camera IMOU A52P", "Camera imou a52p"))
                .isNull();
        assertThat(ProductContent.descriptionHtml("<p> </p>", "Camera")).isNull();
        assertThat(ProductContent.descriptionHtml(null, "Camera")).isNull();
    }

    @Test
    void imagesSplitJoinedUrlsDropDuplicatesAndNonHttp() {
        assertThat(ProductContent.images(
                        "https://cdn.example.com/a.png",
                        List.of(
                                "https://cdn.example.com/a.pnghttps://cdn.example.com/b.png",
                                "https://cdn.example.com/c.png, https://cdn.example.com/d.png",
                                "javascript:alert(1)",
                                "/local.png")))
                .containsExactly(
                        "https://cdn.example.com/a.png",
                        "https://cdn.example.com/b.png",
                        "https://cdn.example.com/c.png",
                        "https://cdn.example.com/d.png");
    }

    @Test
    void specsShowUnitsAndSkipUrlsJsonAndDuplicates() {
        var specs = ProductContent.specs(List.of(
                new SpecRow("display.size_inches", "Kích thước màn hình", "27", "27 inch", "inch"),
                new SpecRow("cpu.cores", "Số lõi CPU", "6", "6", "count"),
                new SpecRow("display.resolution_width_px", "Độ phân giải", "2560", "2560", "pixel"),
                new SpecRow("display.refresh_rate_hz", "Tần số quét", "144 Hz", "144Hz", "Hz"),
                new SpecRow(null, "Kích thước màn hình", null, "27 inch IPS", null),
                new SpecRow(null, "Ảnh", null, "https://cdn.example.com/a.png", null),
                new SpecRow(null, "Tùy chọn", null, "{\"a\":1}", null),
                new SpecRow(null, "Màu sắc", null, "  Đen  ", null),
                new SpecRow(null, "Bảo hành", null, "", null)));
        assertThat(specs)
                .containsExactly(
                        new Spec("Kích thước màn hình", "27 inch"),
                        new Spec("Số lõi CPU", "6"),
                        new Spec("Độ phân giải", "2560 px"),
                        new Spec("Tần số quét", "144 Hz"),
                        new Spec("Màu sắc", "Đen"));
    }
}
