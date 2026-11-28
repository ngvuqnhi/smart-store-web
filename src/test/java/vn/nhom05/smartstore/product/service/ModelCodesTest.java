package vn.nhom05.smartstore.product.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import vn.nhom05.smartstore.product.service.ModelCodes.Item;

/** Tên sản phẩm lấy từ các nhóm gom nhầm trên Supabase ngày 21/11/2026 (1 = CellphoneS, 2 = Hoàng Hà, 3 = Phúc Anh). */
class ModelCodesTest {
    static Item item(long key, String name, long retailer) {
        return new Item(key, name, new long[] {retailer});
    }

    @Test
    void codesAreModelNumbersNotSpecs() {
        assertThat(ModelCodes.of(
                        "Laptop HP EliteBook 6 G1i 13 BQ9M6PT (Ultra 7 255U/ 16GB/ 512GB SSD/ 13.3 inch WUXGA/ Win11)"))
                .containsExactly("BQ9M6PT");
        assertThat(
                        ModelCodes.of(
                                "Màn hình gaming Viewsonic VX2758A-2k-PRO-3 (27.0Inch/ QHD (2560x1440)/ 1ms/ 240Hz/ 300 cd/m2/ IPS)"))
                .containsExactly("VX2758A-2K-PRO-3");
        assertThat(ModelCodes.of("Laptop Asus (i5-1235U/ RTX4050/ 120Hz/ 1235U/ DDR5-5600/ Win11/ Gen5)"))
                .isEmpty();
        assertThat(ModelCodes.of("Màn hình VSP IP2706SG (27Inch/ Full HD/ 1ms/ 120Hz)"))
                .containsExactly("IP2706SG");
    }

    @Test
    void splitsAWrongGroupIntoRealModels() {
        // Nhóm "HP EliteBook 6 G1i" gom nhiều cấu hình: chỉ ghép đúng cặp cùng mã máy giữa hai nhà bán.
        var models = ModelCodes.sameModel(List.of(
                item(1, "Laptop HP EliteBook 6 G1I 13 BQ9L8PT", 1),
                item(2, "Laptop HP EliteBook 6 G1I 13 BQ9M6PT", 1),
                item(3, "Laptop HP EliteBook 6 G1i 13 BQ9L8PT (Ultra 5 225U/ 16GB/ 512GB SSD/ 13.3 inch WUXGA)", 3),
                item(
                        4,
                        "Laptop HP EliteBook 6 G1i 13 BQ9M3PT (Ultra 5 225U/ 16GB/ 512GB SSD/ 13.3 inch WUXGA Touch)",
                        3),
                item(5, "Laptop HP EliteBook 6 G1i 13 BQ9M6PT (Ultra 7 255U/ 16GB/ 512GB SSD/ 13.3 inch WUXGA)", 3)));
        assertThat(models).containsExactlyInAnyOrder(List.of(1L, 3L), List.of(2L, 5L));
    }

    @Test
    void doesNotPairDifferentConfigurations() {
        // Mã chung của cả dòng máy (AN16S, A27Qi) lặp ở hai sản phẩm cùng nhà bán nên không dùng để ghép.
        assertThat(ModelCodes.sameModel(List.of(
                        item(1, "Laptop Acer Gaming Nitro ProPanel AN16S-61-R193", 1),
                        item(2, "Laptop Acer Gaming Nitro ProPanel AN16S 41 R337 (R7 260/ 16GB/ 512GB SSD)", 3),
                        item(3, "Laptop Acer Gaming Nitro ProPanel AN16S 71 58WQ (Core 5 210H/ 32GB/ 512GB SSD)", 3))))
                .isEmpty();
        assertThat(ModelCodes.sameModel(List.of(
                        item(1, "Màn hình Xiaomi A27Qi (ELA5812EU) (27 inch/2K/IPS/100HZ/6MS)", 2),
                        item(2, "Màn hình Xiaomi A27Qi 2026 (ELA6568EU) (27 inch/2K/IPS/120HZ/6MS) - Chính hãng", 2),
                        item(3, "Màn hình Xiaomi A27Qi 2026 (27Inch/ 2K/ 6ms/ 120Hz/ 300cd/m2/ IPS)", 3))))
                .isEmpty();
        // Bản -R là model khác: chỉ ghép VA249HG với VA249HG.
        assertThat(ModelCodes.sameModel(List.of(
                        item(1, "Màn hình ASUS VA249HG (23.8 inch/FHD/IPS/120Hz/1ms) - Chính hãng", 2),
                        item(2, "Màn hình Asus VA249HG (23.8Inch/ Full HD/ 1ms/ 120Hz/ 300cd/m2/ IPS)", 3),
                        item(3, "Màn hình Asus VA249HG-R (23.8Inch/ Full HD/ 1ms/ 120Hz/ 300cd/m2/ IPS)", 3))))
                .containsExactly(List.of(1L, 2L));
    }

    @Test
    void productsWithoutAVisibleRetailerAreNotEvidence() {
        // Nhà bán bị tắt: sản phẩm không còn nhà bán nào. Trước đây mã riêng của nó làm lần nạp catalog ném lỗi.
        assertThat(ModelCodes.sameModel(List.of(
                        item(1, "Laptop HP EliteBook 6 G1I 13 BQ9L8PT", 1),
                        item(2, "Laptop HP EliteBook 6 G1i 13 BQ9L8PT (Ultra 5 225U/ 16GB/ 512GB SSD)", 3),
                        item(3, "Laptop HP EliteBook 6 G1i 13 BQ9M6PT", 1),
                        new Item(4, "Laptop HP EliteBook 6 G1i 13 ZZ7Q4PT (Ultra 7 255U/ 32GB/ 1TB SSD)", new long[0]),
                        new Item(5, "Laptop HP EliteBook 6 G1i 13 BQ9L8PT", new long[0]))))
                .containsExactly(List.of(1L, 2L));
    }
}
