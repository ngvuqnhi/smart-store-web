package vn.nhom05.smartstore.product.dto;

import java.util.List;

public record ProductPage(List<Product> items, int page, int size, int total) {}
