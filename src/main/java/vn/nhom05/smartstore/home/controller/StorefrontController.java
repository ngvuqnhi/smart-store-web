package vn.nhom05.smartstore.home.controller;

import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import vn.nhom05.smartstore.product.dto.CatalogFilter;
import vn.nhom05.smartstore.product.dto.Comparison;
import vn.nhom05.smartstore.product.service.CatalogService;

@Controller
public class StorefrontController {
    private static final int PRODUCTS_PER_PAGE = 24;
    private static final int OFFERS_PER_PAGE = 30;
    private static final int COMPARISONS_PER_PAGE = 15;

    private final CatalogService catalog;

    public StorefrontController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @ModelAttribute
    void common(Model model) {
        model.addAttribute("activePage", "");
    }

    private String page(Model model, String title, String active, String template) {
        model.addAttribute("pageTitle", title);
        model.addAttribute("activePage", active);
        return template;
    }

    @GetMapping("/")
    String home(Model model) {
        model.addAttribute("categories", catalog.topCategories(8));
        model.addAttribute("products", catalog.featured(8));
        return page(model, "Tìm sản phẩm, chọn nhà cung cấp", "home", "home/index");
    }

    @GetMapping("/products")
    String products(
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "") String category,
            @RequestParam(defaultValue = "featured") String sort,
            @RequestParam(defaultValue = "false") boolean inStock,
            CatalogFilter filters,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam Map<String, String> params,
            Model model) {
        filters = filters.withTraits(params);
        model.addAttribute("categories", catalog.categories());
        var result = catalog.page(q, category, sort, inStock, page, PRODUCTS_PER_PAGE, filters);
        model.addAttribute("result", result);
        model.addAttribute("filters", filters);
        model.addAttribute("facets", catalog.facets(q, category, filters));
        model.addAttribute(
                "filterCount",
                filters.activeCount() + (q.isBlank() ? 0 : 1) + (category.isBlank() ? 0 : 1) + (inStock ? 1 : 0));
        model.addAttribute(
                "pagerBase",
                ServletUriComponentsBuilder.fromCurrentRequest()
                        .replaceQueryParam("page")
                        .build()
                        .toUriString());
        model.addAttribute(
                "hasOldPrices",
                result.items().stream()
                        .anyMatch(p -> !p.bestOffer().freshness().state().equals("recent")));
        model.addAttribute("q", q);
        model.addAttribute("correctedQuery", catalog.correctedQuery(q));
        model.addAttribute("category", category);
        model.addAttribute("categoryName", catalog.categoryName(category));
        model.addAttribute("sort", sort);
        model.addAttribute("inStock", inStock);
        return page(model, "Khám phá sản phẩm", "products", "product/list");
    }

    @GetMapping("/products/{id}")
    String product(@PathVariable String id, Model model) {
        var product = catalog.product(id);
        model.addAttribute("product", product);
        model.addAttribute("products", catalog.related(product, 4));
        model.addAttribute("specSections", catalog.specSections(product.specs()));
        model.addAttribute("warranties", catalog.warranties(product));
        return page(model, product.name(), "products", "product/detail");
    }

    @GetMapping("/categories")
    String categories(Model model) {
        model.addAttribute("categories", catalog.categories());
        return page(model, "Khám phá theo danh mục", "categories", "category/list");
    }

    @GetMapping("/suppliers")
    String suppliers(Model model) {
        model.addAttribute("suppliers", catalog.suppliers());
        return page(model, "Các nhà cung cấp", "suppliers", "supplier/list");
    }

    @GetMapping("/suppliers/compare")
    String compare(
            @RequestParam(defaultValue = "") String category, @RequestParam(defaultValue = "0") int page, Model model) {
        model.addAttribute("categories", catalog.categories());
        model.addAttribute("suppliers", catalog.suppliers());
        model.addAttribute("result", catalog.comparison(category, page, COMPARISONS_PER_PAGE));
        model.addAttribute("category", category);
        return page(model, "So sánh nhà cung cấp", "suppliers", "supplier/compare");
    }

    @GetMapping("/suppliers/{id}")
    String supplier(@PathVariable String id, @RequestParam(defaultValue = "0") int page, Model model) {
        model.addAttribute("supplier", catalog.supplier(id));
        model.addAttribute("result", catalog.supplierOffers(id, page, OFFERS_PER_PAGE));
        return page(model, "Thông tin nhà cung cấp", "suppliers", "supplier/detail");
    }

    @GetMapping("/cart")
    String cart(Model model) {
        return page(model, "Giỏ nhu cầu mua sắm", "cart", "cart/index");
    }

    @GetMapping("/compare")
    String compare(@RequestParam(defaultValue = "") String ids, Model model) {
        if (ids.length() > 600) ids = ids.substring(0, 600);
        var comparison = catalog.compare(List.of(ids.split(",")));
        model.addAttribute("comparison", comparison);
        model.addAttribute("maxCompare", Comparison.MAX_PRODUCTS);
        String title = comparison.products().size() < 2
                ? "So sánh sản phẩm"
                : "So sánh "
                        + String.join(
                                " vs ",
                                comparison.products().stream()
                                        .map(c -> c.name())
                                        .toList());
        return page(model, title.length() > 160 ? title.substring(0, 157) + "…" : title, "products", "product/compare");
    }

    @GetMapping("/recommendations")
    String recommendations(Model model) {
        model.addAttribute("categories", catalog.categories());
        model.addAttribute("brands", catalog.brands());
        return page(model, "Gợi ý phù hợp với nhu cầu", "recommendations", "recommendation/request");
    }

    @GetMapping("/login")
    String login(Model model) {
        return page(model, "Đăng nhập", "login", "auth/login");
    }

    @GetMapping("/register")
    String register(Model model) {
        return page(model, "Tạo tài khoản", "login", "auth/register");
    }

    @GetMapping("/verify")
    String verify(Model model) {
        return page(model, "Xác thực tài khoản", "login", "auth/verify");
    }

    @GetMapping("/forgot-password")
    String forgotPassword(Model model) {
        return page(model, "Quên mật khẩu", "login", "auth/forgot");
    }

    @GetMapping("/profile")
    String profile(Model model) {
        return page(model, "Trang cá nhân", "profile", "user/profile");
    }

    @GetMapping("/onboarding")
    String onboarding(Model model) {
        model.addAttribute("mode", "onboarding");
        return page(model, "Khảo sát sở thích", "profile", "user/preferences");
    }

    @GetMapping("/profile/preferences")
    String preferences(Model model) {
        model.addAttribute("mode", "edit");
        return page(model, "Sở thích mua sắm", "profile", "user/preferences");
    }

    @GetMapping("/profile/{mode:email|phone|password|verify}")
    String accountEdit(@PathVariable String mode, Model model) {
        model.addAttribute("mode", mode);
        String title =
                switch (mode) {
                    case "email" -> "Đổi email";
                    case "phone" -> "Đổi số điện thoại";
                    case "password" -> "Đổi mật khẩu";
                    default -> "Xác thực email hoặc số điện thoại";
                };
        return page(model, title, "profile", "user/account-edit");
    }

    @GetMapping("/admin")
    String admin(Model model) {
        return page(model, "Tổng quan quản trị", "admin", "admin/index");
    }
}
