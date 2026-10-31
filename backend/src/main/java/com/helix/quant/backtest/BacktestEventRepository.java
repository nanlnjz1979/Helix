package com.helix.quant.backtest;

import java.util.List;

/**
 * 回测事件仓储。
 *
 * <p>{@link #insertIfAbsent} 以 eventId 为幂等键；{@link #upsertSubmissionLog} 写入提交阶段的
 * 日志条目；{@link #findAfterSequence} 按序号增量读取，供断点续传。</p>
 */
public interface BacktestEventRepository {
    /** 幂等写入事件：不存在时插入并返回 true，已存在返回 false。 */
    boolean insertIfAbsent(BacktestEvent event);

    void upsertSubmissionLog(String runId, String level, String message);

    List<BacktestEvent> findAfterSequence(String runId, long sequence);

    /** 在已锁定 run 的事务内分配下一事件序号；生产实现须使用数据库聚合查询。 */
    default long nextSequence(String runId) {
        return 1L;
    }
}
