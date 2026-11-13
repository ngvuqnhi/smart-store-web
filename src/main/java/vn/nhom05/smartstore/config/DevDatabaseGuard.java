package vn.nhom05.smartstore.config;

import java.util.Locale;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.flyway.FlywayConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * Profile dev nạp catalog mẫu (db/dev) và tạo tài khoản demo có mật khẩu công khai. Chặn chạy dev với database không
 * nằm trên máy này (ví dụ Supabase) trước khi Flyway chạy, để dữ liệu mẫu không lẫn vào database dùng chung.
 */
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
                            + ". Khi nối Supabase hoặc database dùng"
                            + " chung, chạy với SPRING_PROFILES_ACTIVE=prod.");
    }

    /** jdbc:postgresql://host[:port][,host2[:port]]/db?... — mọi host phải là máy này; không ghi host là localhost. */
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

    /** Phần host:port của URL, bỏ tên database và tham số (có thể chứa mật khẩu). */
    private static String hosts(String url) {
        String rest = url.startsWith(PREFIX + "//") ? url.substring(PREFIX.length() + 2) : url;
        return rest.split("[/?]", 2)[0];
    }
}
