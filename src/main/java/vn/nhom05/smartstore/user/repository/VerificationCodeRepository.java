package vn.nhom05.smartstore.user.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.nhom05.smartstore.common.Rows;

/** Truy cập app.verification_codes: mỗi dòng là một lần gửi mã (chỉ lưu bản băm). */
@Repository
public class VerificationCodeRepository {
    public record Code(UUID id, String target, String codeHash, int attempts, Instant expiresAt) {}

    private final JdbcTemplate db;

    public VerificationCodeRepository(JdbcTemplate db) {
        this.db = db;
    }

    /** Lưu mã mới và vô hiệu các mã cũ cùng mục đích của tài khoản, để chỉ mã gửi sau cùng còn dùng được. */
    public void insert(UUID userId, String purpose, String channel, String target, String codeHash, Instant expiresAt) {
        db.update(
                "UPDATE app.verification_codes SET used_at=now() WHERE user_id=? AND purpose=? AND used_at IS NULL",
                userId,
                purpose);
        db.update(
                "INSERT INTO app.verification_codes(user_id,purpose,channel,target,code_hash,expires_at)"
                        + " VALUES (?,?,?,?,?,?)",
                userId,
                purpose,
                channel,
                target,
                codeHash,
                Timestamp.from(expiresAt));
    }

    /** Mã chưa dùng gần nhất của tài khoản cho mục đích này. */
    public Optional<Code> latestUnused(UUID userId, String purpose) {
        return db
                .query(
                        "SELECT id,target,code_hash,attempts,expires_at FROM app.verification_codes"
                                + " WHERE user_id=? AND purpose=? AND used_at IS NULL ORDER BY created_at DESC LIMIT 1",
                        (r, n) -> new Code(
                                r.getObject("id", UUID.class),
                                r.getString("target"),
                                r.getString("code_hash"),
                                r.getInt("attempts"),
                                Rows.instant(r, "expires_at")),
                        userId,
                        purpose)
                .stream()
                .findFirst();
    }

    /** Thời điểm gửi gần nhất (để chặn gửi lại quá nhanh), null nếu chưa gửi. */
    public Instant lastSentAt(UUID userId, String purpose) {
        return db.query(
                        "SELECT max(created_at) AS at FROM app.verification_codes WHERE user_id=? AND purpose=?",
                        (r, n) -> Rows.instant(r, "at"),
                        userId,
                        purpose)
                .getFirst();
    }

    public long countSentSince(UUID userId, String purpose, Instant since) {
        return db.queryForObject(
                "SELECT count(*) FROM app.verification_codes WHERE user_id=? AND purpose=? AND created_at>=?",
                Long.class,
                userId,
                purpose,
                Timestamp.from(since));
    }

    public void addAttempt(UUID id) {
        db.update("UPDATE app.verification_codes SET attempts=attempts+1 WHERE id=?", id);
    }

    public void markUsed(UUID id) {
        db.update("UPDATE app.verification_codes SET used_at=now() WHERE id=?", id);
    }
}
