package vn.nhom05.smartstore.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class DemoAccountsTest {
    static final String LOCAL = "jdbc:postgresql://localhost:5432/smart_store";
    static final String SUPABASE =
            "jdbc:postgresql://aws-0-ap-southeast-1.pooler.supabase.com:5432/postgres?sslmode=require";

    @Test
    void publicPasswordsOnlyOnThisMachine() {
        assertThatCode(() -> DemoAccounts.checkPasswords(LOCAL, "DemoAdmin123!", "DemoCustomer123!"))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> DemoAccounts.checkPasswords(SUPABASE, "Rieng-Admin-2026", "DemoCustomer123!"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("mật khẩu mẫu công khai");
        assertThatCode(() -> DemoAccounts.checkPasswords(SUPABASE, "Rieng-Admin-2026", "Rieng-Khach-2026"))
                .doesNotThrowAnyException();
    }

    @Test
    void passwordsMustBeSet() {
        assertThatThrownBy(() -> DemoAccounts.checkPasswords(SUPABASE, "", "Rieng-Khach-2026"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DEMO_ADMIN_PASSWORD");
        assertThatThrownBy(() -> DemoAccounts.checkPasswords(LOCAL, "ngan", "Rieng-Khach-2026"))
                .isInstanceOf(IllegalStateException.class);
    }
}
