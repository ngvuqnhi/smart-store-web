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

/** Tạo tài khoản thử (admin, khách hàng) khi bật DEMO_ACCOUNTS; database dùng chung không được dùng mật khẩu mẫu. */
@Configuration
@ConditionalOnProperty(name = "app.demo-accounts", havingValue = "true")
public class DemoAccounts {
    static final String ADMIN_EMAIL = AccountService.DEMO_ADMIN_EMAIL;
    static final String CUSTOMER_EMAIL = AccountService.DEMO_CUSTOMER_EMAIL;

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
            accounts.ensureAccount(ADMIN_EMAIL, "Quản trị thử", adminPassword, "ADMIN");
            accounts.ensureAccount(CUSTOMER_EMAIL, "Khách hàng thử", customerPassword, "CUSTOMER");
            log.info("Tài khoản thử sẵn sàng: {} (ADMIN), {} (CUSTOMER)", ADMIN_EMAIL, CUSTOMER_EMAIL);
        };
    }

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
