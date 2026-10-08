package com.helix.quant.factor;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FactorUniverseTest {

    @Test
    void freezesIndexUniverseWithoutAcceptingClientSymbols() {
        assertThat(FactorResearchService.validateUniverse(Map.of("type", "index", "indexCode", "000300")))
                .isEqualTo(Map.of("type", "index", "indexCode", "000300"));
        assertThatThrownBy(() -> FactorResearchService.validateUniverse(Map.of(
                "type", "index", "indexCode", "000300", "symbols", List.of("000001.SZ"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FactorResearchService.validateUniverse(Map.of("type", "index", "indexCode", "300")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void freezesExplicitSymbolsAndRejectsUnboundedUniverse() {
        Map<String, Object> frozen = FactorResearchService.validateUniverse(Map.of(
                "type", "symbols",
                "symbols", List.of(" 000001.SZ ", "600000.SH", "000001.SZ")));

        assertThat(frozen).containsEntry("type", "symbols");
        assertThat(frozen.get("symbols")).isEqualTo(List.of("000001.SZ", "600000.SH"));
        assertThatThrownBy(() -> frozen.put("type", "all"))
                .isInstanceOf(UnsupportedOperationException.class);

        assertThatThrownBy(() -> FactorResearchService.validateUniverse(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("显式 symbols");
        assertThatThrownBy(() -> FactorResearchService.validateUniverse(Map.of("type", "all_observed_symbols")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("显式 symbols");
        assertThatThrownBy(() -> FactorResearchService.validateUniverse(Map.of("type", "symbols")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不能为空");
        assertThatThrownBy(() -> FactorResearchService.validateUniverse(Map.of("type", "symbols", "symbols", List.of())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不能为空");
        assertThatThrownBy(() -> FactorResearchService.validateUniverse(Map.of("type", "symbols", "symbols", List.of("bad symbol"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("无效");

        List<String> tooMany = new ArrayList<>();
        for (int i = 0; i < 201; i++) {
            tooMany.add(String.format("S%05d.SZ", i));
        }
        assertThatThrownBy(() -> FactorResearchService.validateUniverse(Map.of("type", "symbols", "symbols", tooMany)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("200");
    }
}
