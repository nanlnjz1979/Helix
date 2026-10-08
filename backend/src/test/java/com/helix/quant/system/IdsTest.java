package com.helix.quant.system;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class IdsTest {
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    @Test
    void generatesPrefixTimestampAndUpperHexSuffix() {
        assertThat(Ids.generate("sv_")).matches("^sv_\\d{14}_[0-9A-F]{8}$");
    }

    @Test
    void keepsPrefixWithInnerUnderscore() {
        assertThat(Ids.generate("audit_strategy_"))
                .matches("^audit_strategy_\\d{14}_[0-9A-F]{8}$");
    }

    @Test
    void embedsCurrentUtcTimestamp() {
        String id = Ids.generate("bt_");
        String stamp = id.substring("bt_".length(), "bt_".length() + 14);
        LocalDateTime parsed = LocalDateTime.parse(stamp, TIMESTAMP);
        long deltaSeconds = Math.abs(
                Duration.between(parsed, LocalDateTime.now(ZoneOffset.UTC)).getSeconds());
        assertThat(deltaSeconds).isLessThan(10);
    }

    @Test
    void idsAreUnique() {
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            ids.add(Ids.generate("gw_"));
        }
        assertThat(ids).hasSize(1000);
    }
}
