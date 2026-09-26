package vn.nhom05.smartstore.product.service;

import java.text.Normalizer;
import java.text.NumberFormat;
import java.util.Comparator;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** In-memory presentation data. Replace this service with the catalog API when ready. */
@Service
public class DemoCatalog {
    public record Category(String id, String name, String description, String icon) {}
    public record Supplier(String id, String name, String description, double rating, String location) {}
    public record Offer(String id, String supplierId, String supplierName, long price, int stock, int score) {
        public String formattedPrice() { return money(price); }
        public String stockLabel() { return stock == 0 ? "Hết hàng" : stock < 10 ? "Sắp hết hàng" : "Còn hàng"; }
        public String stockClass() { return stock == 0 ? "out" : stock < 10 ? "low" : "available"; }
    }
    public record Product(String id, String name, String brand, String categoryId, String categoryName,
                          String icon, double rating, String description, List<String> specs, List<Offer> offers) {
        public Offer bestOffer() {
            return offers.stream().filter(o -> o.stock() > 0).min(Comparator.comparingLong(Offer::price))
                    .orElseGet(() -> offers.getFirst());
        }
        /** Chào bán của một nhà cung cấp cho sản phẩm này, dùng cho bảng so sánh. */
        public Optional<Offer> offerFor(String supplierId) {
            return offers.stream().filter(o -> o.supplierId().equals(supplierId)).findFirst();
        }
    }
    private final List<Category> categories = List.of(
        new Category("laptop", "Laptop", "Laptop văn phòng, kỹ thuật và đồ họa", "laptop"),
        new Category("pc", "PC", "Desktop, workstation và mini PC", "pc"),
        new Category("monitor", "Monitor", "Màn hình làm việc, thiết kế và họp trực tuyến", "monitor"),
        new Category("ram", "RAM", "Bộ nhớ DDR4, DDR5 cho PC và laptop", "ram"),
        new Category("ssd", "SSD", "Ổ cứng SSD SATA, NVMe, enterprise", "ssd"),
        new Category("cpu", "CPU", "Bộ xử lý Intel và AMD", "cpu"),
        new Category("gpu", "GPU", "Card đồ họa cho workstation và AI workload", "gpu"),
        new Category("printer", "Printer", "Máy in văn phòng và máy in đa chức năng", "printer")
    );
    private final List<Supplier> suppliers = List.of(
        new Supplier("tech", "Supplier Tech", "Thiết bị công nghệ cho công việc mỗi ngày.", 4.8, "TP. Hồ Chí Minh"),
        new Supplier("office", "Supplier Office", "Giải pháp thiết bị và máy tính văn phòng.", 4.7, "Hà Nội"),
        new Supplier("computer", "Supplier Computer", "Máy tính, linh kiện và thiết bị chuyên dụng.", 4.6, "Đà Nẵng")
    );
    private final List<Product> products = List.of(
        product("dell-latitude-7420", "Dell Latitude 7420 i7 16GB", "Dell", "laptop", 4.7, 25490000, 24, 83, "Intel Core i7-1185G7", "RAM 16GB · SSD 512GB", "Màn hình 14 inch Full HD"),
        product("thinkpad-t14", "Lenovo ThinkPad T14 Gen 4", "Lenovo", "laptop", 4.8, 21610000, 5, 97, "Intel Core i5-1335U", "RAM 16GB · SSD 512GB", "Màn hình 14 inch WUXGA"),
        product("elitebook-840", "HP EliteBook 840 G10", "HP", "laptop", 4.6, 24470000, 7, 93, "Intel Core i5-1335U", "RAM 16GB · SSD 512GB", "Màn hình 14 inch WUXGA"),
        product("vivobook-15", "ASUS Vivobook 15 OLED", "ASUS", "laptop", 4.5, 18610000, 4, 89, "Intel Core i5-13500H", "RAM 16GB · SSD 512GB", "Màn hình OLED 15.6 inch"),
        product("swift-go-14", "Acer Swift Go 14", "Acer", "laptop", 4.3, 16650000, 18, 94, "Intel Core i5-13500H", "RAM 16GB · SSD 512GB", "Màn hình 14 inch"),
        product("optiplex-7010", "Dell OptiPlex 7010 Desktop", "Dell", "pc", 4.5, 15030000, 30, 93, "Intel Core i5-13500", "RAM 16GB · SSD 512GB", "Máy tính để bàn văn phòng"),
        product("prodesk-400", "HP ProDesk 400 G9", "HP", "pc", 4.4, 15290000, 12, 89, "Intel Core i5-12500", "RAM 16GB · SSD 512GB", "Thiết kế Small Form Factor"),
        product("precision-3660", "Dell Precision 3660 Workstation", "Dell", "pc", 4.9, 48010000, 11, 85, "Intel Core i7-13700", "RAM 32GB · SSD 1TB", "Workstation cho thiết kế"),
        product("dell-p2723d", "Dell P2723D 27 inch", "Dell", "monitor", 4.7, 6990000, 16, 91, "Màn hình 27 inch QHD", "Tấm nền IPS", "Chân đế điều chỉnh độ cao"),
        product("kingston-32gb", "Kingston Fury Beast 32GB", "Kingston", "ram", 4.8, 2390000, 28, 92, "Dung lượng 32GB (2 × 16GB)", "DDR4 3200MHz", "Dành cho máy tính để bàn"),
        product("samsung-980", "Samsung 980 SSD NVMe 1TB", "Samsung", "ssd", 4.9, 1890000, 22, 96, "Dung lượng 1TB", "PCIe 3.0 NVMe M.2", "Tốc độ đọc tối đa 3.500 MB/s"),
        product("intel-i5", "Intel Core i5-13400", "Intel", "cpu", 4.7, 5290000, 9, 90, "10 nhân · 16 luồng", "Socket LGA1700", "Xung nhịp tối đa 4.6GHz"),
        product("rtx-4060", "ASUS Dual GeForce RTX 4060", "ASUS", "gpu", 4.8, 8490000, 6, 94, "Bộ nhớ 8GB GDDR6", "NVIDIA GeForce RTX 4060", "Thiết kế hai quạt"),
        product("hp-laserjet", "HP LaserJet Pro M404dn", "HP", "printer", 4.5, 6290000, 0, 87, "Máy in laser đơn sắc", "In hai mặt tự động", "Kết nối USB và Ethernet")
    );

    private Product product(String id, String name, String brand, String categoryId, double rating,
                            long price, int stock, int score, String... specs) {
        Category category = categories.stream().filter(c -> c.id().equals(categoryId)).findFirst().orElseThrow();
        return new Product(id, name, brand, categoryId, category.name(), category.icon(), rating,
            "Khám phá " + name + " và đối chiếu các chào bán để lựa chọn nhà cung cấp phù hợp với nhu cầu của bạn.",
            List.of(specs), List.of(
                new Offer(id + "-tech", "tech", "Supplier Tech", price, stock, score),
                new Offer(id + "-office", "office", "Supplier Office", price + 500000, stock == 0 ? 0 : 15, Math.max(70, score - 4)),
                new Offer(id + "-computer", "computer", "Supplier Computer", price - 300000, 0, Math.max(70, score - 8))));
    }
    public List<Category> categories() { return categories; }
    public List<Supplier> suppliers() { return suppliers; }
    public List<Product> products() { return products; }
    public Optional<Product> find(String id) { return products.stream().filter(p -> p.id().equals(id)).findFirst(); }
    public List<Product> search(String query, String category, String sort, boolean inStock) {
        String needle = normalize(query).trim();
        Comparator<Product> comparator = switch (sort) {
            case "price-asc" -> Comparator.comparingLong(p -> p.bestOffer().price());
            case "price-desc" -> Comparator.comparingLong((Product p) -> p.bestOffer().price()).reversed();
            case "rating" -> Comparator.comparingDouble(Product::rating).reversed();
            default -> (a, b) -> 0;
        };
        return products.stream()
            .filter(p -> category.isBlank() || p.categoryId().equals(category))
            .filter(p -> {
                String searchable = normalize(p.name() + " " + p.brand() + " " + p.categoryName() + " " + String.join(" ", p.specs()) + " " + p.offers().stream().map(Offer::supplierName).toList());
                return Arrays.stream(needle.split("\\s+")).allMatch(searchable::contains);
            })
            .filter(p -> !inStock || p.bestOffer().stock() > 0).sorted(comparator).toList();
    }
    private static String normalize(String input) {
        return Normalizer.normalize(input, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).replace('đ', 'd');
    }
    public static String money(long price) { return NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(price) + " ₫"; }
}
