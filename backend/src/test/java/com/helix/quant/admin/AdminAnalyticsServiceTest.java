package com.helix.quant.admin;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 数据分析服务：窗口夹取与日序列铺平。
 *
 * <p>用固定时钟把「今天」钉在 2026-10-10，再用一个返回稀疏数据的假仓库验证：
 * 窗口外的日期被忽略、窗口内每一天都补齐（缺的补 0 / null）、成功率只按终态计算。</p>
 */
class AdminAnalyticsServiceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-10T12:00:00Z"), ZoneOffset.UTC);
    private static final LocalDate TODAY = LocalDate.of(2026, 10, 10);

    @Test
    void clampsRequestedWindowToValidRange() {
        assertEquals(30, AdminAnalyticsService.clamp(0), "非法值应回落到默认窗口");
        assertEquals(30, AdminAnalyticsService.clamp(-5));
        assertEquals(7, AdminAnalyticsService.clamp(7));
        assertEquals(365, AdminAnalyticsService.clamp(1000), "过大的窗口应被截到上限");
    }

    @Test
    void defaultsToThirtyDayWindow() {
        AdminAnalytics analytics = new AdminAnalyticsService(new StubRepository(), CLOCK).get();

        assertEquals(30, analytics.range().days());
        assertEquals(TODAY.minusDays(29), analytics.range().from());
        assertEquals(TODAY, analytics.range().to());
        assertEquals(30, analytics.runs().daily().size());
        assertEquals(30, analytics.users().daily().size());
        assertEquals(30, analytics.duration().daily().size());
    }

    @Test
    void fillsEveryDayAndIgnoresDataOutsideTheWindow() {
        // 窗口为 10-06 ~ 10-10；仓库里故意混入窗口外的 10-01 和 10-20
        StubRepository repository = new StubRepository();
        repository.runDays.put(LocalDate.of(2026, 10, 7), new AdminAnalytics.Runs.Day(LocalDate.of(2026, 10, 7), 4, 3, 1, 0));
        repository.runDays.put(LocalDate.of(2026, 10, 20), new AdminAnalytics.Runs.Day(LocalDate.of(2026, 10, 20), 9, 9, 0, 0));
        repository.newUsers.put(LocalDate.of(2026, 10, 9), 2L);
        repository.activeUsers.put(LocalDate.of(2026, 10, 9), 5L);

        AdminAnalytics analytics = new AdminAnalyticsService(repository, CLOCK).get(5);

        assertEquals(5, analytics.runs().daily().size());
        assertEquals(LocalDate.of(2026, 10, 6), analytics.runs().daily().get(0).date());
        assertEquals(LocalDate.of(2026, 10, 10), analytics.runs().daily().get(4).date());
        // 10-07 有数据，其余补 0
        assertEquals(4L, analytics.runs().daily().get(1).total());
        assertEquals(0L, analytics.runs().daily().get(0).total());
        assertEquals(4L, analytics.runs().total(), "窗口外的 10-20 不应计入");
        // 用户序列同样按天补齐
        assertEquals(2L, analytics.users().daily().get(3).newUsers());
        assertEquals(5L, analytics.users().daily().get(3).activeUsers());
        assertEquals(0L, analytics.users().daily().get(0).activeUsers());
        // 没有耗材样本的日期是 null，而不是 0
        assertNull(analytics.duration().daily().get(0).averageMs());
    }

    @Test
    void computesSuccessRateOverTerminalRunsOnly() {
        StubRepository repository = new StubRepository();
        // 6 条提交：3 成功、1 失败、0 超时，另有 2 条仍在途
        repository.runDays.put(LocalDate.of(2026, 10, 10), new AdminAnalytics.Runs.Day(LocalDate.of(2026, 10, 10), 6, 3, 1, 0));

        AdminAnalytics.Runs runs = new AdminAnalyticsService(repository, CLOCK).get(5).runs();

        assertEquals(6L, runs.total());
        assertEquals(3L, runs.succeeded());
        assertEquals(1L, runs.failed());
        assertEquals(0.75d, runs.successRate(), 0.0001d, "成功率分母只算终态，不含在途");
    }

    @Test
    void successRateIsZeroWhenNothingHasFinished() {
        StubRepository repository = new StubRepository();
        repository.runDays.put(LocalDate.of(2026, 10, 10), new AdminAnalytics.Runs.Day(LocalDate.of(2026, 10, 10), 3, 0, 0, 0));

        AdminAnalytics.Runs runs = new AdminAnalyticsService(repository, CLOCK).get(5).runs();

        assertEquals(0d, runs.successRate(), 0.0001d);
    }

    @Test
    void carriesUsageAndFailureDistributionsThrough() {
        StubRepository repository = new StubRepository();
        repository.featureUsage = List.of(
                new AdminAnalytics.FeatureUsage("backtest", 12),
                new AdminAnalytics.FeatureUsage("factor_research", 4));
        repository.failureReasons = List.of(new AdminAnalytics.FailureReason("GATEWAY_TIMEOUT", 3));

        AdminAnalytics analytics = new AdminAnalyticsService(repository, CLOCK).get(5);

        assertNotNull(analytics.generatedAt());
        assertEquals(2, analytics.usage().size());
        assertEquals("backtest", analytics.usage().get(0).feature());
        assertEquals(1, analytics.failures().size());
        assertEquals("GATEWAY_TIMEOUT", analytics.failures().get(0).reason());
        assertTrue(analytics.range().from().isBefore(analytics.range().to()));
    }

    /** 返回预设稀疏数据的假仓库；默认空。 */
    private static final class StubRepository implements AdminAnalyticsRepository {
        private final Map<LocalDate, AdminAnalytics.Runs.Day> runDays = new LinkedHashMap<>();
        private final Map<LocalDate, Long> newUsers = new LinkedHashMap<>();
        private final Map<LocalDate, Long> activeUsers = new LinkedHashMap<>();
        private final Map<LocalDate, AdminAnalytics.Duration.Day> durationDays = new LinkedHashMap<>();
        private List<AdminAnalytics.FeatureUsage> featureUsage = List.of();
        private List<AdminAnalytics.FailureReason> failureReasons = List.of();

        @Override
        public Aggregates load(LocalDate from, LocalDate to) {
            long newInRange = newUsers.values().stream().mapToLong(Long::longValue).sum();
            return new Aggregates(runDays, newUsers, activeUsers, durationDays, 42L, newInRange, featureUsage, failureReasons);
        }
    }
}
