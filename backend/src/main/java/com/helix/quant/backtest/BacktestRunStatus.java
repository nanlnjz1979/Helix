package com.helix.quant.backtest;

/**
 * 回测运行状态机取值。
 *
 * <p>正常推进：CREATED → SUBMITTING → QUEUED → RUNNING → PERSISTING → SUCCEEDED。
 * 取消分支：CANCELLING → CANCELLED。失败终态：FAILED / TIMED_OUT。
 * 终态（SUCCEEDED/CANCELLED/FAILED/TIMED_OUT）之后不再迁移；仅 FAILED/TIMED_OUT/CANCELLED 可重试。
 * 落库字符串为小写（见 {@link JdbcBacktestRunRepository}），本枚举名为大写。
 */
public enum BacktestRunStatus {
    CREATED, SUBMITTING, QUEUED, RUNNING, PERSISTING,
    CANCELLING, SUCCEEDED, CANCELLED, FAILED, TIMED_OUT
}
