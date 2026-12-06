package vn.nhom05.smartstore;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import vn.nhom05.smartstore.product.dto.DataFreshness;

class DataFreshnessTest {
    private final Instant now = Instant.parse("2026-12-05T07:00:00Z");

    @Test
    void warnsAtThreeDaysWithoutCallingRecentDataLive() {
        assertThat(DataFreshness.at(now.minusSeconds(259199).toString(), now).state())
                .isEqualTo("recent");
        var stale = DataFreshness.at(now.minusSeconds(259200).toString(), now);
        assertThat(stale.state()).isEqualTo("stale");
        assertThat(stale.label()).contains("3 ngày");
    }

    @Test
    void missingMalformedAndFutureDatesAreUnknown() {
        for (String value : new String[] {null, "bad-date", now.plusSeconds(301).toString()})
            assertThat(DataFreshness.at(value, now).state()).isEqualTo("unknown");
    }
}
