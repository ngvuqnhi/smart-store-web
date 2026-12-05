package vn.nhom05.smartstore.admin.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import java.time.Instant;

@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record SupplierFreshness(String id, String name, long offers, Instant lastCrawledAt, Instant lastUpdatedAt) {}
