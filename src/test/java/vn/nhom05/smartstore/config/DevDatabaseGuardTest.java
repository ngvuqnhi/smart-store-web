package vn.nhom05.smartstore.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DevDatabaseGuardTest {
    @ParameterizedTest
    @ValueSource(
            strings = {
                "jdbc:postgresql://localhost:5432/smart_store",
                "jdbc:postgresql://127.0.0.1:55441/smart_store_test",
                "jdbc:postgresql://LOCALHOST/smart_store",
                "jdbc:postgresql://[::1]:5432/smart_store",
                "jdbc:postgresql:smart_store"
            })
    void allowsDatabasesOnThisMachine(String url) {
        assertThat(DevDatabaseGuard.isLocal(url)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "jdbc:postgresql://aws-0-ap-southeast-1.pooler.supabase.com:5432/postgres?sslmode=require",
                "jdbc:postgresql://db.abcdefgh.supabase.co:5432/postgres",
                "jdbc:postgresql://ep-cool-darkness-123456.ap-southeast-1.aws.neon.tech/neondb?sslmode=require",
                "jdbc:postgresql://localhost:5432,db.example.org:5432/smart_store",
                "jdbc:postgresql://localhost.example.org/smart_store",
                "jdbc:mysql://localhost/smart_store"
            })
    void blocksSharedOrRemoteDatabases(String url) {
        assertThat(DevDatabaseGuard.isLocal(url)).isFalse();
    }

    @Test
    void errorNamesTheHostButNeverThePassword() {
        assertThatThrownBy(() -> DevDatabaseGuard.check(
                        "jdbc:postgresql://aws-0-ap-southeast-1.pooler.supabase.com:5432/postgres?password=bimat"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("aws-0-ap-southeast-1.pooler.supabase.com")
                .hasMessageContaining("SPRING_PROFILES_ACTIVE=prod")
                .hasMessageNotContaining("bimat");
    }
}
