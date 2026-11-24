package vn.nhom05.smartstore.user.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import vn.nhom05.smartstore.common.Rows;
import vn.nhom05.smartstore.user.dto.Account;
import vn.nhom05.smartstore.user.dto.UserSummary;

/** Truy cập bảng app.users. */
@Repository
public class UserRepository {
    /** Dữ liệu đăng nhập; chỉ dùng trong lớp service, không trả ra API. */
    public record Credentials(UUID id, String passwordHash, String role, String status) {}

    private static final RowMapper<Account> ACCOUNT = (r, n) -> new Account(
            r.getObject("id", UUID.class),
            r.getString("email"),
            r.getString("full_name"),
            r.getString("role"),
            r.getString("status"),
            r.getBoolean("tracking_opt_out"));

    private final JdbcTemplate db;

    public UserRepository(JdbcTemplate db) {
        this.db = db;
    }

    public Optional<Account> findById(UUID id) {
        return db
                .query("SELECT id,email,full_name,role,status,tracking_opt_out FROM app.users WHERE id=?", ACCOUNT, id)
                .stream()
                .findFirst();
    }

    public Optional<Credentials> findCredentials(String email) {
        return db
                .query(
                        "SELECT id,password_hash,role,status FROM app.users WHERE lower(email)=lower(?)",
                        (r, n) -> new Credentials(
                                r.getObject("id", UUID.class),
                                r.getString("password_hash"),
                                r.getString("role"),
                                r.getString("status")),
                        email)
                .stream()
                .findFirst();
    }

    public List<UserSummary> findRecent(int limit) {
        return db.query(
                "SELECT id,email,full_name,role,status,created_at FROM app.users ORDER BY created_at DESC LIMIT ?",
                (r, n) -> new UserSummary(
                        r.getObject("id", UUID.class),
                        r.getString("email"),
                        r.getString("full_name"),
                        r.getString("role"),
                        r.getString("status"),
                        Rows.instant(r, "created_at")),
                limit);
    }

    public void insert(UUID id, String email, String fullName, String passwordHash) {
        db.update(
                "INSERT INTO app.users(id,email,full_name,password_hash) VALUES (?,?,?,?)",
                id,
                email,
                fullName,
                passwordHash);
    }

    /** Tạo tài khoản nếu email chưa có (dùng cho tài khoản thử cố định). */
    public void insertIfAbsent(String email, String fullName, String passwordHash, String role) {
        db.update(
                "INSERT INTO app.users(email,full_name,password_hash,role) VALUES (?,?,?,?) ON CONFLICT DO NOTHING",
                email,
                fullName,
                passwordHash,
                role);
    }

    public void updatePasswordHash(UUID id, String passwordHash) {
        db.update("UPDATE app.users SET password_hash=? WHERE id=?", passwordHash, id);
    }

    public void updateProfile(UUID id, String fullName, boolean trackingOptOut) {
        db.update("UPDATE app.users SET full_name=?,tracking_opt_out=? WHERE id=?", fullName, trackingOptOut, id);
    }

    /** Khóa bảng đến hết transaction để hai admin đổi quyền cùng lúc không làm mất quản trị viên cuối cùng. */
    public void lockForAccessChange() {
        db.execute("LOCK TABLE app.users IN SHARE ROW EXCLUSIVE MODE");
    }

    public void updateAccess(UUID id, String role, String status) {
        db.update("UPDATE app.users SET role=?,status=? WHERE id=?", role, status, id);
    }

    public long countActiveAdmins() {
        return db.queryForObject("SELECT count(*) FROM app.users WHERE role='ADMIN' AND status='ACTIVE'", Long.class);
    }
}
