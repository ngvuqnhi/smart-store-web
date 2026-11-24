package vn.nhom05.smartstore.admin.service;

import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import vn.nhom05.smartstore.admin.dto.AccessRequest;
import vn.nhom05.smartstore.admin.dto.DashboardStats;
import vn.nhom05.smartstore.admin.dto.SupplierFreshness;
import vn.nhom05.smartstore.admin.repository.AdminRepository;
import vn.nhom05.smartstore.user.dto.Account;
import vn.nhom05.smartstore.user.dto.UserSummary;
import vn.nhom05.smartstore.user.service.AccountService;

/**
 * Thống kê, quản lý quyền/trạng thái tài khoản và kiểm tra độ mới catalog. Admin không chỉnh giá. Dữ liệu tài khoản do
 * chức năng user quản lý: đi qua AccountService như mọi chức năng khác, không gọi thẳng UserRepository.
 */
@Service
public class AdminService {
    private static final int USER_LIMIT = 200;

    private final AdminRepository admin;
    private final AccountService accounts;

    public AdminService(AdminRepository admin, AccountService accounts) {
        this.admin = admin;
        this.accounts = accounts;
    }

    public DashboardStats dashboard() {
        return admin.dashboard();
    }

    public List<UserSummary> users() {
        return accounts.recent(USER_LIMIT);
    }

    public List<SupplierFreshness> catalogStatus() {
        return admin.catalogStatus();
    }

    public Account changeAccess(UUID actorId, UUID targetId, AccessRequest request) {
        return accounts.changeAccess(actorId, targetId, request.role(), request.status());
    }
}
