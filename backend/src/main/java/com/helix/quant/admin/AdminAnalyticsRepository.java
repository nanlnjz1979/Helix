package com.helix.quant.admin;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 数据分析聚合数据读取端口。
 *
 * <p>返回的日粒度序列是<b>稀疏</b>的（只含当天真有数据的日期），补齐空日由
 * {@link AdminAnalyticsService} 负责——把「按天铺平」这件事放在一处，SQL 只做分组统计。</p>
 */
public interface AdminAnalyticsRepository {

    /**
     * 读取窗口 [from, to]（含两端，UTC 自然日）内的全部聚合。
     *
     * @param from 窗口起始日（含）
     * @param to 窗口结束日（含）
     */
    Aggregates load(LocalDate from, LocalDate to);

    /**
     * 原始聚合结果（各字段口径见 {@link AdminAnalytics} 对应嵌套记录的注释）。
     *
     * @param runDays 按 UTC 日的回测提交/终态数量
     * @param newUsers 按 UTC 日的新增用户数
     * @param activeUsers 按 UTC 日的活跃用户数（当日提交过回测的去重 owner）
     * @param durationDays 按 UTC 日的执行/排队耗时
     * @param totalUsers 平台累计用户数
     * @param newUsersInRange 窗口内新增用户数
     * @param featureUsage 窗口内各功能提交次数
     * @param failureReasons 窗口内失败/超时回测的错误码分布
     */
    record Aggregates(
            Map<LocalDate, AdminAnalytics.Runs.Day> runDays,
            Map<LocalDate, Long> newUsers,
            Map<LocalDate, Long> activeUsers,
            Map<LocalDate, AdminAnalytics.Duration.Day> durationDays,
            long totalUsers,
            long newUsersInRange,
            List<AdminAnalytics.FeatureUsage> featureUsage,
            List<AdminAnalytics.FailureReason> failureReasons) { }
}
