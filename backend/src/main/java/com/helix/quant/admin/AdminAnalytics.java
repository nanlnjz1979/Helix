package com.helix.quant.admin;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 数据分析：对已有事实表做「时间维度聚合」与「结构分布」。
 *
 * <p>只回答两个问题——<b>随时间怎么变</b>（趋势）和<b>构成是什么</b>（分布）。
 * 因此这里刻意不放：当前值快照（→ 运营总览 {@code /api/v1/admin/overview}）、
 * 逐条明细（→ 审计日志 / 积分流水 / 用户管理）、单次运行的产出指标（→ 回测结果 / 因子研究）、
 * 机器资源指标（→ 系统监控 {@code /api/v1/admin/system/metrics}）。
 * 一个指标只在一个地方出现，避免两个页面各算一遍、口径还各说各话。</p>
 *
 * <p>日粒度一律按 <b>UTC 自然日</b> 切分，与后端其余部分（{@code OffsetDateTime.now(ZoneOffset.UTC)}）保持一致；
 * 边界用 {@code created_at AT TIME ZONE 'UTC'} 显式固定，不依赖数据库会话时区。</p>
 *
 * @param generatedAt 快照生成时间
 * @param range 统计窗口（含首尾两天）
 * @param runs 回测提交趋势与整体成功率
 * @param users 用户新增/活跃趋势
 * @param duration 回测执行与排队耗时趋势
 * @param usage 功能使用构成
 * @param failures 失败原因构成
 */
public record AdminAnalytics(
        OffsetDateTime generatedAt,
        Range range,
        Runs runs,
        Users users,
        Duration duration,
        List<FeatureUsage> usage,
        List<FailureReason> failures) {

    public AdminAnalytics {
        usage = usage == null ? List.of() : List.copyOf(usage);
        failures = failures == null ? List.of() : List.copyOf(failures);
    }

    /**
     * 统计窗口；按 UTC 自然日，含 from 与 to 两端。
     *
     * @param days 窗口天数（请求值会被夹到 1~365）
     */
    public record Range(LocalDate from, LocalDate to, int days) { }

    /**
     * 回测提交趋势与整体成功率。
     *
     * <p>{@code total} 是窗口内<b>提交</b>的回测数（含仍在排队/运行的）；
     * {@code successRate} 的分母只取<b>已出终态</b>的数量（succeeded + failed + timedOut），
     * 把在途任务算进分母会人为拉低成功率。无终态样本时成功率为 0。</p>
     */
    public record Runs(List<Day> daily, long total, long succeeded, long failed, long timedOut, double successRate) {

        public Runs {
            daily = daily == null ? List.of() : List.copyOf(daily);
        }

        /** 单日提交量与各终态数量；date 为 UTC 自然日，窗口内每天一条（无数据补 0）。 */
        public record Day(LocalDate date, long total, long succeeded, long failed, long timedOut) { }
    }

    /**
     * 用户趋势。
     *
     * @param total 平台累计用户数（读趋势时的分母，不是管理入口）
     * @param newInRange 窗口内新增用户数
     */
    public record Users(List<Day> daily, long total, long newInRange) {

        public Users {
            daily = daily == null ? List.of() : List.copyOf(daily);
        }

        /** 单日新增与活跃；活跃 = 当日提交过回测的去重用户数（没有其他活跃信号可用）。 */
        public record Day(LocalDate date, long newUsers, long activeUsers) { }
    }

    /** 回测耗时趋势，数据来自已落库的资源用量与排队时间。 */
    public record Duration(List<Day> daily) {

        public Duration {
            daily = daily == null ? List.of() : List.copyOf(daily);
        }

        /**
         * 单日耗时；当天无样本时各字段为 null（前端断开曲线，而不是画成 0）。
         *
         * @param averageMs 平均执行耗时
         * @param p95Ms 执行耗时 P95
         * @param averageQueueMs 平均排队时长（提交到开始执行）
         */
        public record Day(LocalDate date, Double averageMs, Double p95Ms, Double averageQueueMs) { }
    }

    /**
     * 功能使用构成：窗口内各功能的提交次数。
     *
     * @param feature 功能键，取值 {@code backtest} / {@code factor_research} / {@code simulator}，中文名由前端映射
     */
    public record FeatureUsage(String feature, long count) { }

    /**
     * 失败原因构成：窗口内失败/超时回测的错误码分布。
     *
     * @param reason 错误码；缺失时归为 {@code UNKNOWN}
     */
    public record FailureReason(String reason, long count) { }
}
