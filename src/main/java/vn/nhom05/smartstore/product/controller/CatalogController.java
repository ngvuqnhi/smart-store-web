package vn.nhom05.smartstore.product.controller;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.nhom05.smartstore.product.dto.Category;
import vn.nhom05.smartstore.product.dto.Offer;
import vn.nhom05.smartstore.product.dto.PricePoint;
import vn.nhom05.smartstore.product.dto.Product;
import vn.nhom05.smartstore.product.dto.ProductPage;
import vn.nhom05.smartstore.product.dto.Supplier;
import vn.nhom05.smartstore.product.service.CatalogService;

/** API đọc catalog: danh mục, nhà cung cấp, sản phẩm, chào bán và lịch sử giá. */
@RestController
@RequestMapping("/api/v1")
public class CatalogController {
    private final CatalogService catalog;

    public CatalogController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/categories")
    public List<Category> categories() {
        return catalog.categories();
    }

    @GetMapping("/suppliers")
    public List<Supplier> suppliers() {
        return catalog.suppliers();
    }

    @GetMapping("/suppliers/{id}")
    public Supplier supplier(@PathVariable String id) {
        return catalog.supplier(id);
    }

    @GetMapping("/products")
    public ProductPage products(
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "") String category,
            @RequestParam(defaultValue = "featured") String sort,
            @RequestParam(defaultValue = "false") boolean inStock,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return catalog.page(q, category, sort, inStock, page, size);
    }

    @GetMapping("/products/{id}")
    public Product product(@PathVariable String id, @RequestParam(required = false) UUID variantId) {
        return catalog.product(id, variantId);
    }

    @GetMapping("/variants/{id}/offers")
    public List<Offer> offers(@PathVariable UUID id) {
        return catalog.offers(id);
    }

    @GetMapping("/offers/{id}/history")
    public List<PricePoint> history(@PathVariable UUID id) {
        return catalog.history(id);
    }

    @GetMapping("/offers/{id}/redirect")
    public ResponseEntity<Void> redirect(@PathVariable UUID id) {
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(catalog.sourceUrl(id))
                .build();
    }
}
