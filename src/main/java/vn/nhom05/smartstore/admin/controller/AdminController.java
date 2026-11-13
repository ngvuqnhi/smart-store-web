package vn.nhom05.smartstore.admin.controller;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.nhom05.smartstore.admin.dto.AccessRequest;
import vn.nhom05.smartstore.admin.dto.DashboardStats;
import vn.nhom05.smartstore.admin.dto.SupplierFreshness;
import vn.nhom05.smartstore.admin.service.AdminService;
import vn.nhom05.smartstore.user.dto.Account;
import vn.nhom05.smartstore.user.dto.UserSummary;
import vn.nhom05.smartstore.user.service.AccountService;

/** Chỉ role ADMIN gọi được (SecurityConfig). */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {
    private final AdminService admin;
    private final AccountService accounts;

    public AdminController(AdminService admin, AccountService accounts) {
        this.admin = admin;
        this.accounts = accounts;
    }

    @GetMapping("/dashboard")
    public DashboardStats dashboard() {
        return admin.dashboard();
    }

    @GetMapping("/users")
    public List<UserSummary> users() {
        return admin.users();
    }

    @PatchMapping("/users/{id}")
    public Account changeAccess(@PathVariable UUID id, @Valid @RequestBody AccessRequest body) {
        return admin.changeAccess(accounts.currentId(), id, body);
    }

    @GetMapping("/catalog-status")
    public List<SupplierFreshness> catalogStatus() {
        return admin.catalogStatus();
    }
}
