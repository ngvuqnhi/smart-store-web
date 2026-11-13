package vn.nhom05.smartstore.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.nhom05.smartstore.user.repository.UserRepository;

/** Tạo sẵn tài khoản admin/khách để thử ở môi trường dev/test; không chạy ở prod. */
@Configuration
@Profile({"dev", "test"})
@ConditionalOnProperty(name = "app.sample-data", havingValue = "true")
public class DemoAccounts {
    @Bean
    ApplicationRunner seedAccounts(
            UserRepository users,
            PasswordEncoder encoder,
            @Value("${app.demo-admin-password}") String adminPassword,
            @Value("${app.demo-customer-password}") String customerPassword) {
        return args -> {
            users.insertIfAbsent("admin@example.test", "Quản trị mẫu", encoder.encode(adminPassword), "ADMIN");
            users.insertIfAbsent(
                    "customer@example.test", "Khách hàng mẫu", encoder.encode(customerPassword), "CUSTOMER");
        };
    }
}
