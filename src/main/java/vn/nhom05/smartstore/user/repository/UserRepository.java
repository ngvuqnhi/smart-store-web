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
    /**
     * Dữ liệu đăng nhập; chỉ dùng trong lớp service, không trả ra API. verified: email đã xác thực và số điện thoại (nếu
     * có) đã xác thực.
     */
    public record Credentials(UUID id, String passwordHash, String role, String status, boolean verified) {}

    private static final String ACCOUNT_COLUMNS =
            "id,email,full_name,role,status,tracking_opt_out,phone,email_verified_at,phone_verified_at";
    private static final RowMapper<Account> ACCOUNT = (r, n) -> new Account(
            r.getObject("id", UUID.class),
            r.getString("email"),
            r.getString("full_name"),
            r.getString("role"),
            r.getString("status"),
            r.getBoolean("tracking_opt_out"),
            r.getString("phone"),
            r.getObject("email_verified_at") != null,
            r.getObject("phone_verified_at") != null,
            null);
    private static final String CREDENTIALS =
            "SELECT id,password_hash,role,status,(email_verified_at IS NOT NULL OR phone_verified_at IS NOT NULL) AS"
                    + " verified FROM app.users WHERE ";
    private static final RowMapper<Credentials> CREDENTIAL = (r, n) -> new Credentials(
            r.getObject("id", UUID.class),
            r.getString("password_hash"),
            r.getString("role"),
            r.getString("status"),
            r.getBoolean("verified"));

    private final JdbcTemplate db;

    public UserRepository(JdbcTemplate db) {
        this.db = db;
    }

    public Optional<Account> findById(UUID id) {
        return db.query("SELECT " + ACCOUNT_COLUMNS + " FROM app.users WHERE id=?", ACCOUNT, id).stream()
                .findFirst();
    }

    public Optional<Credentials> findCredentials(String email) {
        return db.query(CREDENTIALS + "lower(email)=lower(?)", CREDENTIAL, email).stream()
                .findFirst();
    }

    /** phone đã chuẩn hóa (0912345678). */
    public Optional<Credentials> findCredentialsByPhone(String phone) {
        return db.query(CREDENTIALS + "phone=?", CREDENTIAL, phone).stream().findFirst();
    }

    public boolean emailTaken(String email) {
        return db.queryForObject("SELECT count(*) FROM app.users WHERE lower(email)=lower(?)", Long.class, email) > 0;
    }

    public boolean phoneTaken(String phone) {
        return db.queryForObject("SELECT count(*) FROM app.users WHERE phone=?", Long.class, phone) > 0;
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

    /** Tài khoản mới tự đăng ký: chưa xác thực email lẫn số điện thoại. */
    public void insert(UUID id, String email, String phone, String fullName, String passwordHash) {
        db.update(
                "INSERT INTO app.users(id,email,phone,full_name,password_hash) VALUES (?,?,?,?,?)",
                id,
                email,
                phone,
                fullName,
                passwordHash);
    }

    /** Tạo tài khoản nếu email chưa có (dùng cho tài khoản thử cố định), coi như đã xác thực email. */
    public void insertIfAbsent(String email, String fullName, String passwordHash, String role) {
        db.update(
                "INSERT INTO app.users(email,full_name,password_hash,role,email_verified_at) VALUES (?,?,?,?,now())"
                        + " ON CONFLICT DO NOTHING",
                email,
                fullName,
                passwordHash,
                role);
    }

    public void markEmailVerified(UUID id) {
        db.update("UPDATE app.users SET email_verified_at=coalesce(email_verified_at, now()) WHERE id=?", id);
    }

    public void markPhoneVerified(UUID id) {
        db.update("UPDATE app.users SET phone_verified_at=coalesce(phone_verified_at, now()) WHERE id=?", id);
    }

    /** Đổi số điện thoại sau khi đã xác nhận mã SMS gửi tới số mới. */
    public void updatePhone(UUID id, String phone) {
        db.update("UPDATE app.users SET phone=?,phone_verified_at=now() WHERE id=?", phone, id);
    }

    public String passwordHash(UUID id) {
        return db.queryForObject("SELECT password_hash FROM app.users WHERE id=?", String.class, id);
    }

    /** Đổi email sau khi đã xác nhận mã gửi tới email mới. */
    public void updateEmail(UUID id, String email) {
        db.update("UPDATE app.users SET email=?,email_verified_at=now() WHERE id=?", email, id);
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
