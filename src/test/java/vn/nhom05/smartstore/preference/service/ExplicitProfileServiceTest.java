package vn.nhom05.smartstore.preference.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ExplicitProfileServiceTest {
    @Test
    void registryMatchesTheSpecCodes() {
        assertThat(ExplicitProfileRegistry.DOMAINS.keySet())
                .containsExactly(
                        "education",
                        "software_development",
                        "it_operations",
                        "it_consulting",
                        "content_creation",
                        "streaming",
                        "gaming",
                        "design",
                        "office_productivity",
                        "business",
                        "general");
        assertThat(ExplicitProfileRegistry.BUDGETS.keySet())
                .containsExactly("under_10m", "10m_15m", "15m_20m", "20m_30m", "30m_50m", "over_50m", "flexible");
        assertThat(ExplicitProfileRegistry.BUDGETS.get("over_50m").maxVnd()).isNull();
        assertThat(ExplicitProfileRegistry.BUDGETS.get("flexible").minVnd()).isNull();
    }
}
