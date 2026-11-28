package vn.nhom05.smartstore.user.dto;

import java.util.Collection;
import java.util.UUID;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.User;

/**
 * Tài khoản cho Spring Security: tên đăng nhập là mã tài khoản. verified=false khi email hoặc số điện thoại chưa xác
 * thực; kiểm tra sau khi mật khẩu đúng để không lộ email nào đã đăng ký.
 */
public class AccountUser extends User {
    private final UUID id;
    private final boolean verified;

    public AccountUser(
            UUID id,
            String passwordHash,
            boolean enabled,
            boolean verified,
            Collection<? extends GrantedAuthority> authorities) {
        super(id.toString(), passwordHash, enabled, true, true, true, authorities);
        this.id = id;
        this.verified = verified;
    }

    public UUID id() {
        return id;
    }

    public boolean verified() {
        return verified;
    }
}
