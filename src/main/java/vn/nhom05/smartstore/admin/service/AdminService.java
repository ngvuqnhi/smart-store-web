package vn.nhom05.smartstore.admin.service;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.nhom05.smartstore.admin.dto.AccessRequest;
import vn.nhom05.smartstore.admin.dto.DashboardStats;
import vn.nhom05.smartstore.admin.dto.SupplierFreshness;
import vn.nhom05.smartstore.admin.repository.AdminRepository;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.user.dto.Account;
import vn.nhom05.smartstore.user.dto.UserSummary;
import vn.nhom05.smartstore.user.repository.UserRepository;

/** Thống kê, quản lý quyền/trạng thái tài khoản và kiểm tra độ mới catalog. Admin không chỉnh giá. */
@Service
public class AdminService {
    private static final Set<String> ROLES = Set.of("CUSTOMER", "ADMIN");
    private static final Set<String> STATUSES = Set.of("ACTIVE", "LOCKED");
    private static final int USER_LIMIT = 200;

    private final AdminRepository admin;
    private final UserRepository users;

    public AdminService(AdminRepository admin, UserRepository users) {
        this.admin = admin;
        this.users = users;
    }

    public DashboardStats dashboard() {
        return admin.dashboard();
    }

    public List<UserSummary> users() {
        return users.findRecent(USER_LIMIT);
    }

    public List<SupplierFreshness> catalogStatus() {
        return admin.catalogStatus();
    }

    /** Đổi vai trò/trạng thái. Không cho tự khóa hoặc tự hạ quyền, và luôn còn ít nhất một admin hoạt động. */
    @Transactional
    public Account changeAccess(UUID actorId, UUID targetId, AccessRequest request) {
        if (!ROLES.contains(request.role()) || !STATUSES.contains(request.status()))
            throw ApiException.invalid("Vai trò hoặc trạng thái không hợp lệ.");
        users.lockForAccessChange();
        users.findById(targetId).orElseThrow(ApiException::missing);
        if (actorId.equals(targetId)
                && (!request.role().equals("ADMIN") || !request.status().equals("ACTIVE")))
            throw ApiException.conflict("Không tự khóa hoặc hạ quyền tài khoản quản trị đang dùng.");
        users.updateAccess(targetId, request.role(), request.status());
        if (users.countActiveAdmins() == 0) throw ApiException.conflict("Cần ít nhất một quản trị viên hoạt động.");
        return users.findById(targetId).orElseThrow(ApiException::missing);
    }
}
