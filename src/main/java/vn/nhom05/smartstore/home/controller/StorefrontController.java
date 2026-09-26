package vn.nhom05.smartstore.home.controller;

import java.util.Comparator;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import vn.nhom05.smartstore.product.service.DemoCatalog;

@Controller
public class StorefrontController {
    private static final long MAX_BUDGET = 1000000000L;
    private final DemoCatalog catalog;
    public StorefrontController(DemoCatalog catalog) { this.catalog = catalog; }

    @ModelAttribute
    void common(Model model) {
        model.addAttribute("categories", catalog.categories());
        model.addAttribute("suppliers", catalog.suppliers());
        model.addAttribute("activePage", "");
    }
    private String page(Model model, String title, String active, String template) {
        model.addAttribute("pageTitle", title);
        model.addAttribute("activePage", active);
        return template;
    }
    @GetMapping("/")
    String home(Model model) {
        model.addAttribute("products", catalog.products().subList(0, 8));
        return page(model, "Tìm sản phẩm, chọn nhà cung cấp", "home", "home/index");
    }
    @GetMapping("/products")
    String products(@RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "") String category,
                    @RequestParam(defaultValue = "featured") String sort, @RequestParam(defaultValue = "false") boolean inStock, Model model) {
        model.addAttribute("products", catalog.search(q, category, sort, inStock));
        model.addAttribute("q", q);
        model.addAttribute("category", category);
        model.addAttribute("sort", sort);
        model.addAttribute("inStock", inStock);
        return page(model, "Khám phá sản phẩm", "products", "product/list");
    }
    @GetMapping("/products/{id}")
    String product(@PathVariable String id, Model model) {
        var product = catalog.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        model.addAttribute("product", product);
        model.addAttribute("products", catalog.products().stream().filter(p -> p.categoryId().equals(product.categoryId()) && !p.id().equals(id)).limit(4).toList());
        return page(model, product.name(), "products", "product/detail");
    }
    @GetMapping("/categories")
    String categories(Model model) { return page(model, "Khám phá theo danh mục", "categories", "category/list"); }
    @GetMapping("/suppliers")
    String suppliers(Model model) { return page(model, "Các nhà cung cấp", "suppliers", "supplier/list"); }
    @GetMapping("/suppliers/compare")
    String compare(@RequestParam(defaultValue = "") String category, Model model) {
        model.addAttribute("products", catalog.search("", category, "featured", false));
        model.addAttribute("category", category);
        return page(model, "So sánh nhà cung cấp", "suppliers", "supplier/compare");
    }
    @GetMapping("/suppliers/{id}")
    String supplier(@PathVariable String id, Model model) {
        model.addAttribute("supplier", catalog.suppliers().stream().filter(s -> s.id().equals(id)).findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND)));
        model.addAttribute("products", catalog.products());
        return page(model, "Thông tin nhà cung cấp", "suppliers", "supplier/detail");
    }
    @GetMapping("/cart")
    String cart(Model model) {
        model.addAttribute("allProducts", catalog.products());
        return page(model, "Giỏ nhu cầu mua sắm", "cart", "cart/index");
    }
    /** Lọc chào bán còn hàng trong ngân sách rồi sắp theo điểm minh họa. */
    private List<DemoCatalog.Product> matches(String category, long budget, int limit) {
        return catalog.search("", category, "featured", true).stream()
            .filter(p -> p.bestOffer().price() <= budget)
            .sorted(Comparator.comparingInt((DemoCatalog.Product p) -> p.bestOffer().score()).reversed()).limit(limit).toList();
    }
    private static long clampBudget(long budget) { return Math.max(0, Math.min(budget, MAX_BUDGET)); }
    @GetMapping("/recommendations")
    String recommendations(@RequestParam(defaultValue = "") String category, @RequestParam(defaultValue = "30000000") long budget,
                           @RequestParam(defaultValue = "false") boolean submitted, Model model) {
        long validBudget = clampBudget(budget);
        model.addAttribute("category", category);
        model.addAttribute("budget", validBudget);
        model.addAttribute("submitted", submitted);
        model.addAttribute("products", matches(category, validBudget, 4));
        return page(model, "Gợi ý phù hợp với nhu cầu", "recommendations", "recommendation/request");
    }
    @GetMapping("/recommendations/results")
    String recommendationResults(@RequestParam(defaultValue = "") String category, @RequestParam(defaultValue = "30000000") long budget, Model model) {
        long validBudget = clampBudget(budget);
        var matches = matches(category, validBudget, 12);
        model.addAttribute("category", category);
        model.addAttribute("categoryName", catalog.categories().stream().filter(c -> c.id().equals(category)).findFirst()
            .map(DemoCatalog.Category::name).orElse("Tất cả danh mục"));
        model.addAttribute("budget", validBudget);
        model.addAttribute("budgetLabel", DemoCatalog.money(validBudget));
        model.addAttribute("products", matches);
        model.addAttribute("topScore", matches.stream().mapToInt(p -> p.bestOffer().score()).max().orElse(0));
        return page(model, "Danh sách đề xuất", "recommendations", "recommendation/results");
    }
    @GetMapping("/login")
    String login(Model model) { return page(model, "Đăng nhập", "login", "auth/login"); }
    @GetMapping("/register")
    String register(Model model) { return page(model, "Tạo tài khoản", "login", "auth/register"); }
    @GetMapping("/profile")
    String profile(Model model) { return page(model, "Trang cá nhân", "profile", "user/profile"); }
    @GetMapping("/admin")
    String admin(Model model) {
        model.addAttribute("products", catalog.products());
        return page(model, "Tổng quan quản trị", "admin", "admin/index");
    }
}
