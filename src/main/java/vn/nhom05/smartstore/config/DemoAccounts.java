package vn.nhom05.smartstore.config;

import java.nio.charset.StandardCharsets;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vn.nhom05.smartstore.user.service.AccountService;

/**
 * Hai tài khoản thử cố định: admin@example.test (ADMIN) và customer@example.test (CUSTOMER). Bật bằng
 * {@code app.demo-accounts}: dev/test bật sẵn với mật khẩu công khai trong README; database dùng chung (Neon) chỉ bật
 * khi {@code DEMO_ACCOUNTS=true} và mật khẩu đặt riêng trong .env. Mỗi lần khởi động đưa hai tài khoản về đúng vai trò,
 * trạng thái hoạt động và mật khẩu đã cấu hình, nên lỡ khóa/đổi quyền khi thử thì khởi động lại là về như cũ.
 */
@Configuration
@ConditionalOnProperty(name = "app.demo-accounts", havingValue = "true")
public class DemoAccounts {
    static final String ADMIN_EMAIL = AccountService.DEMO_ADMIN_EMAIL;
    static final String CUSTOMER_EMAIL = AccountService.DEMO_CUSTOMER_EMAIL;

    /** Mật khẩu mặc định của dev/test, ghi công khai trong README; không được dùng cho database dùng chung. */
    static final Set<String> PUBLIC_PASSWORDS = Set.of("DemoAdmin123!", "DemoCustomer123!");

    private static final Logger log = LoggerFactory.getLogger(DemoAccounts.class);

    @Bean
    ApplicationRunner seedAccounts(
            AccountService accounts,
            @Value("${spring.datasource.url}") String url,
            @Value("${app.demo-admin-password:}") String adminPassword,
            @Value("${app.demo-customer-password:}") String customerPassword) {
        checkPasswords(url, adminPassword, customerPassword);
        return args -> {
            // Admin trước, để luôn còn một admin hoạt động trước khi đưa tài khoản khách về CUSTOMER.
            accounts.ensureAccount(ADMIN_EMAIL, "Quản trị thử", adminPassword, "ADMIN");
            accounts.ensureAccount(CUSTOMER_EMAIL, "Khách hàng thử", customerPassword, "CUSTOMER");
            log.info("Tài khoản thử sẵn sàng: {} (ADMIN), {} (CUSTOMER)", ADMIN_EMAIL, CUSTOMER_EMAIL);
        };
    }

    /** Dừng khởi động nếu thiếu mật khẩu, hoặc dùng mật khẩu công khai với database không nằm trên máy này. */
    static void checkPasswords(String url, String... passwords) {
        boolean local = DevDatabaseGuard.isLocal(url);
        for (String password : passwords) {
            int bytes = password.getBytes(StandardCharsets.UTF_8).length;
            if (password.isBlank() || password.length() < 8 || bytes > 72)
                throw new IllegalStateException("DEMO_ACCOUNTS=true cần DEMO_ADMIN_PASSWORD và DEMO_CUSTOMER_PASSWORD"
                        + " dài 8 ký tự đến 72 byte (đặt trong .env).");
            if (!local && PUBLIC_PASSWORDS.contains(password))
                throw new IllegalStateException(
                        "Database dùng chung không được dùng mật khẩu mẫu công khai trong README."
                                + " Đặt DEMO_ADMIN_PASSWORD và DEMO_CUSTOMER_PASSWORD riêng trong .env.");
        }
    }
}
