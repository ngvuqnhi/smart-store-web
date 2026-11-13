package vn.nhom05.smartstore.admin.dto;

/** pendingEvents: sự kiện chưa gửi sang pipeline dữ liệu (synced_at còn trống). */
public record DashboardStats(long users, long events, long requests, long products, long pendingEvents) {}
