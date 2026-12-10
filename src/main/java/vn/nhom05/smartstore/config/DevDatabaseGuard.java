package vn.nhom05.smartstore.config;

import java.util.Locale;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.flyway.FlywayConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** Chỉ cho Flyway chạy migration trên database ở máy local, tránh ghi nhầm database dùng chung. */
@Configuration
@Profile("dev")
public class DevDatabaseGuard {
    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "::1");
    private static final String PREFIX = "jdbc:postgresql:";

    @Bean
    FlywayConfigurationCustomizer onlyLocalDatabase(@Value("${spring.datasource.url}") String url) {
        return configuration -> check(url);
    }

    static void check(String url) {
        if (!isLocal(url))
            throw new IllegalStateException(
                    "Profile dev nạp dữ liệu mẫu và tài khoản demo nên chỉ chạy với database trên"
                            + " máy này, nhưng database đang trỏ tới " + hosts(url)
                            + ". Database dùng chung đặt bằng SHARED_DB_* và chạy với"
                            + " SPRING_PROFILES_ACTIVE=prod.");
    }

    static boolean isLocal(String url) {
        if (!url.startsWith(PREFIX)) return false;
        if (!url.startsWith(PREFIX + "//")) return true;
        for (String hostPort : hosts(url).split(",")) {
            String host =
                    hostPort.startsWith("[") ? hostPort.substring(1, hostPort.indexOf(']')) : hostPort.split(":")[0];
            if (!LOCAL_HOSTS.contains(host.toLowerCase(Locale.ROOT))) return false;
        }
        return true;
    }

    private static String hosts(String url) {
        String rest = url.startsWith(PREFIX + "//") ? url.substring(PREFIX.length() + 2) : url;
        return rest.split("[/?]", 2)[0];
    }
}
