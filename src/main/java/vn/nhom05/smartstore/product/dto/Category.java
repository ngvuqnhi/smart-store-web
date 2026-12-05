package vn.nhom05.smartstore.product.dto;

public record Category(String id, String code, String name, String icon, String parentId, long productCount) {}
