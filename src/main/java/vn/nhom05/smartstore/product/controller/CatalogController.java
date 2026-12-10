package vn.nhom05.smartstore.product.controller;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.nhom05.smartstore.product.dto.CatalogFacets;
import vn.nhom05.smartstore.product.dto.CatalogFilter;
import vn.nhom05.smartstore.product.dto.Category;
import vn.nhom05.smartstore.product.dto.PageResult;
import vn.nhom05.smartstore.product.dto.PricePoint;
import vn.nhom05.smartstore.product.dto.Product;
import vn.nhom05.smartstore.product.dto.ProductCard;
import vn.nhom05.smartstore.product.dto.Supplier;
import vn.nhom05.smartstore.product.service.CatalogService;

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
    public PageResult<ProductCard> products(
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "") String category,
            @RequestParam(defaultValue = "featured") String sort,
            @RequestParam(defaultValue = "false") boolean inStock,
            CatalogFilter filters,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam Map<String, String> params) {
        return catalog.page(q, category, sort, inStock, page, size, filters.withTraits(params));
    }

    @GetMapping("/products/filters")
    public CatalogFacets filters(
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "") String category,
            CatalogFilter filters,
            @RequestParam Map<String, String> params) {
        return catalog.facets(q, category, filters.withTraits(params));
    }

    @GetMapping("/products/{id}")
    public Product product(@PathVariable String id) {
        return catalog.product(id);
    }

    @GetMapping("/offers/{id}/history")
    public List<PricePoint> history(@PathVariable String id) {
        return catalog.history(id);
    }

    @GetMapping("/offers/{id}/redirect")
    public ResponseEntity<Void> redirect(@PathVariable String id) {
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(catalog.sourceUrl(id))
                .build();
    }
}
