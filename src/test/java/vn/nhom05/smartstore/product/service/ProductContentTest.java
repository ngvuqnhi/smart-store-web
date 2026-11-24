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
        assertThat(ProductContent.descriptionHtml("Màn hình IPS <3 viền mỏng\n\nChân đế xoay 90 độ", "Tên"))
                .isEqualTo("<p>Màn hình IPS &lt;3 viền mỏng</p><p>Chân đế xoay 90 độ</p>");
    }

    @Test
    void dashLinesBecomeAListAndNegativeNumbersStayText() {
        assertThat(ProductContent.descriptionHtml(
                        "- Chip đồ họa: GeForce RTX 4060Ti\n- - Chế độ OC : 2565 MHz\n-5°C đến 45°C khi hoạt động",
                        "VGA"))
                .isEqualTo("<ul><li>Chip đồ họa: GeForce RTX 4060Ti</li><li>Chế độ OC : 2565 MHz</li></ul>"
                        + "<p>-5°C đến 45°C khi hoạt động</p>");
    }

    @Test
    void retailerPromotionsAreNotProductInformation() {
        // Mẫu thật trong catalog: CellphoneS ghi banner khuyến mãi hết hạn vào description, AppleCare+ và "Test".
        assertThat(ProductContent.descriptionHtml(
                        "Ưu đãi TẾT \"ANt\" từ ngày 04.02 - 25.02 Giảm thêm 5% tối đa 1 triệu (Nhận mã tại trang sản phẩm)\n"
                                + "Ngày cuối chương trình, chỉ áp dụng thanh toán online 100% hoặc thanh toán tại cửa hàng",
                        "Laptop ASUS"))
                .isNull();
        assertThat(ProductContent.descriptionHtml(
                        "Hotsale từ ngày 01/01-04/01 : Giảm giá chỉ còn 550,000đ (số lượng có hạn). Ngày cuối hotsale.",
                        "Chuột"))
                .isNull();
        assertThat(ProductContent.descriptionHtml(
                        "Dự kiến nhận hàng từ ngày 9/4\nXem chi tiết dịch vụ AppleCare+\n×\nĐiều kiện đăng ký:\n"
                                + "- Thiết bị mới kích hoạt trong vòng 7 ngày",
                        "iPad"))
                .isNull();
        assertThat(ProductContent.descriptionHtml("Test", "iPhone")).isNull();
        // Hoàng Hà, FPT Shop: câu SEO và giá cũ bị bỏ, câu mô tả giữ lại (bỏ dấu nháy lẻ).
        assertThat(ProductContent.descriptionHtml(
                        "Mua Màn hình Dell E2725H Giá Rẻ, Nhiều Ưu Đãi Tại Hoàng Hà Mobile. Free Ship Toàn Quốc.",
                        "Dell"))
                .isNull();
        assertThat(ProductContent.descriptionHtml(
                        "Khám phá ViewSonic VG1457 với hai màn hình IPS 14 inch, thiết kế gập. Xem giá 7.890.000đ, kiểm"
                                + " tra ưu đãi tại Hoàng Hà Mobile ngay!",
                        "ViewSonic VG1457"))
                .isEqualTo("<p>Khám phá ViewSonic VG1457 với hai màn hình IPS 14 inch, thiết kế gập.</p>");
        assertThat(ProductContent.descriptionHtml(
                        "\"PC E-Power Office 45 được trang bị AMD Ryzen 7 5700G. Mua ngay với giá tốt tại FPT Shop\"",
                        "PC E-Power Office 45"))
                .isEqualTo("<p>PC E-Power Office 45 được trang bị AMD Ryzen 7 5700G.</p>");
        assertThat(ProductContent.descriptionHtml(
                        "Màn hình LG 24U411A-B hiển thị ổn định cho học tập. Giá chỉ 2.270.000₫ tại Hoàng Hà Mobile.",
                        "LG 24U411A-B"))
                .isEqualTo("<p>Màn hình LG 24U411A-B hiển thị ổn định cho học tập.</p>");
        assertThat(ProductContent.descriptionHtml(
                        "\"MSI Claw 7 AI+ với Intel Core Ultra 7 258V, màn hình 120 Hz. Mua gái tốt ở FPTShop\"",
                        "MSI Claw"))
                .isEqualTo("<p>MSI Claw 7 AI+ với Intel Core Ultra 7 258V, màn hình 120 Hz.</p>");
        // Phong Vũ: dòng "TẠI ĐÂY" là link chết; "giảm tiếng ồn" không phải khuyến mãi.
        assertThat(ProductContent.descriptionHtml(
                        "- Kích thước: 43\"\n- Chính sách bảo hành: TẠI ĐÂY\n- Quạt giảm tiếng ồn", "Tivi"))
                .isEqualTo("<ul><li>Kích thước: 43&quot;</li><li>Quạt giảm tiếng ồn</li></ul>");
    }

    @Test
    void promotionalHtmlBlocksAreRemoved() {
        // short_description của CellphoneS là khối khuyến mãi HTML có thực thể (&atilde;).
        assertThat(ProductContent.descriptionHtml(
                        "<div class=\"cps-additional-note\"><p>Ưu đ&atilde;i <span style=\"color:red\">TẾT</span> từ"
                                + " ng&agrave;y 04.02 - 25.02</p><p>Ng&agrave;y cuối chương tr&igrave;nh, chỉ &aacute;p"
                                + " dụng thanh to&aacute;n online</p></div>",
                        "Laptop"))
                .isNull();
        assertThat(ProductContent.descriptionHtml(
                        "<ul><li>Hiệu năng mạnh với Intel Core i7</li><li>Trả góp 0% qua thẻ</li></ul>", "Laptop"))
                .isEqualTo("<ul><li>Hiệu năng mạnh với Intel Core i7</li></ul>");
    }

    @Test
    void descriptionThatOnlyRepeatsTheNameIsHidden() {
        assertThat(ProductContent.descriptionHtml("Camera IMOU A52P", "Camera imou a52p"))
                .isNull();
        assertThat(ProductContent.descriptionHtml("<p> </p>", "Camera")).isNull();
        assertThat(ProductContent.descriptionHtml(null, "Camera")).isNull();
    }

    @Test
    void cardThumbnailUsesTheResizedCellphonesImage() {
        assertThat(ProductContent.thumbnail("https://cdn2.cellphones.com.vn/x/media/catalog/product/a.png"))
                .isEqualTo("https://cdn2.cellphones.com.vn/358x/media/catalog/product/a.png");
        assertThat(ProductContent.thumbnail("https://phucanhcdn.com/media/product/x/a.jpg"))
                .isEqualTo("https://phucanhcdn.com/media/product/x/a.jpg");
        assertThat(ProductContent.thumbnail(null)).isNull();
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

    @Test
    void htmlLineBreaksBecomeCommasButDecimalCommasStay() {
        var specs = ProductContent.specs(List.of(
                new SpecRow(null, "Trọng lượng", null, "2,2 Kg", null),
                new SpecRow(null, "ports_slots", null, "1 x USB-C <br> 2 x USB-A<br>", null),
                new SpecRow(null, "product_state", null, "- Mới, đầy đủ phụ kiện<br>", null),
                new SpecRow(null, "Âm thanh", null, "<p>DTS X</p><p>Loa 2W</p>", null),
                new SpecRow(null, "laptop_khe_doc_the_nho", null, "False", null),
                new SpecRow(null, "flash_sale_price", null, "0.0000", null)));
        assertThat(specs)
                .containsExactly(
                        new Spec("Trọng lượng", "2,2 Kg"),
                        new Spec("Âm thanh", "DTS X, Loa 2W"),
                        new Spec("Cổng kết nối", "1 x USB-C, 2 x USB-A"),
                        new Spec("Khe đọc thẻ nhớ", "Không"),
                        new Spec("Tình trạng máy", "Mới, đầy đủ phụ kiện"));
    }
}
