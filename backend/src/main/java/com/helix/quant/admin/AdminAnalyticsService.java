package com.helix.quant.admin;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * 数据分析服务：把仓库返回的稀疏日序列铺平为窗口内的连续序列，并算出整体口径。
 *
 * <p>窗口按 UTC 自然日计算，默认 30 天，请求的 {@code days} 会被夹到 1~365，避免前端传入
 * 极端值让数据库做全表扫描。日序列在窗口内<b>每天都有值</b>（没有数据的日期补 0 / null），
 * 这样前端折线不会因为缺日而把不相邻的两天连成一段假趋势。</p>
 *
 * <p>多个构造重载用于注入可替换的 {@link Clock}（便于测试固定"今天"）。</p>
 */
@Service
public class AdminAnalyticsService {
    static final int DEFAULT_DAYS = 30;
    static final int MIN_DAYS = 1;
    static final int MAX_DAYS = 365;

    private final AdminAnalyticsRepository repository;
    private final Clock clock;

    @Autowired
    public AdminAnalyticsService(AdminAnalyticsRepository repository) {
        this(repository, Clock.systemUTC());
    }

    public AdminAnalyticsService(AdminAnalyticsRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** 生成默认窗口（近 30 天）的分析结果。 */
    public AdminAnalytics get() {
        return get(DEFAULT_DAYS);
    }

    /** 生成指定天数的分析结果；days 会被夹到 1~365。 */
    public AdminAnalytics get(int days) {
        int window = clamp(days);
        LocalDate to = LocalDate.now(clock);
        LocalDate from = to.minusDays(window - 1L);
        return build(window, from, to, repository.load(from, to));
    }

    private AdminAnalytics build(int days, LocalDate from, LocalDate to,
                                 AdminAnalyticsRepository.Aggregates aggregates) {
        List<AdminAnalytics.Runs.Day> runsDaily = new ArrayList<>();
        List<AdminAnalytics.Users.Day> usersDaily = new ArrayList<>();
        List<AdminAnalytics.Duration.Day> durationDaily = new ArrayList<>();

        long total = 0L;
        long succeeded = 0L;
        long failed = 0L;
        long timedOut = 0L;
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            AdminAnalytics.Runs.Day run = aggregates.runDays()
                    .getOrDefault(day, new AdminAnalytics.Runs.Day(day, 0L, 0L, 0L, 0L));
            runsDaily.add(run);
            total += run.total();
            succeeded += run.succeeded();
            failed += run.failed();
            timedOut += run.timedOut();

            usersDaily.add(new AdminAnalytics.Users.Day(
                    day,
                    aggregates.newUsers().getOrDefault(day, 0L),
                    aggregates.activeUsers().getOrDefault(day, 0L)));

            durationDaily.add(aggregates.durationDays()
                    .getOrDefault(day, new AdminAnalytics.Duration.Day(day, null, null, null)));
        }

        long terminal = succeeded + failed + timedOut;
        double successRate = terminal > 0 ? (double) succeeded / terminal : 0d;

        return new AdminAnalytics(
                OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC),
                new AdminAnalytics.Range(from, to, days),
                new AdminAnalytics.Runs(runsDaily, total, succeeded, failed, timedOut, successRate),
                new AdminAnalytics.Users(usersDaily, aggregates.totalUsers(), aggregates.newUsersInRange()),
                new AdminAnalytics.Duration(durationDaily),
                aggregates.featureUsage(),
                aggregates.failureReasons());
    }

    /** 把请求天数夹到合法区间；非法值（0、负数）回落到默认窗口。 */
    static int clamp(int days) {
        if (days < MIN_DAYS) {
            return DEFAULT_DAYS;
        }
        return Math.min(days, MAX_DAYS);
    }
}
