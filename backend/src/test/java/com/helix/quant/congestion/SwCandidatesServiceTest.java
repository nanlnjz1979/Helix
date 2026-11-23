package com.helix.quant.congestion;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/** {@link SwCandidatesService} 的参数归一化与边界校验。 */
class SwCandidatesServiceTest {

    @Test
    void defaultsToSecondLevelAndDefaultThresholds() {
        assertThat(SwCandidatesService.normalizeLevel(null)).isEqualTo("2");
        assertThat(SwCandidatesService.normalizeLevel("all")).isEqualTo("2");
        assertThat(SwCandidatesService.normalizeLevel("1")).isEqualTo("1");
        assertThat(SwCandidatesService.normalizeDate(null)).isNull();
        assertThat(SwCandidatesService.bounded(
                null, 70.0, 0.0, 100.0, "selfQuantileMax")).isEqualTo(70.0);
        assertThat(SwCandidatesService.bool(null, true)).isTrue();
        assertThat(SwCandidatesService.bool(Boolean.FALSE, true)).isFalse();
    }

    @Test
    void rejectsInvalidLevel() {
        assertThat(catchThrowable(() -> SwCandidatesService.normalizeLevel("3")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("level");
    }

    @Test
    void rejectsInvalidDate() {
        assertThat(catchThrowable(() -> SwCandidatesService.normalizeDate("2026-13-40")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("YYYY-MM-DD");
    }

    @Test
    void rejectsOutOfRangeThresholds() {
        assertThat(catchThrowable(() -> SwCandidatesService.bounded(
                150.0, 70.0, 0.0, 100.0, "selfQuantileMax")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("selfQuantileMax");
        assertThat(catchThrowable(() -> SwCandidatesService.bounded(
                1.5, 0.4, 0.0, 1.0, "singleDayShareMax")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("singleDayShareMax");
    }
}
