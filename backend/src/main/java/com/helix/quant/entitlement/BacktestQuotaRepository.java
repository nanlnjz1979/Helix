package com.helix.quant.entitlement;

import java.time.LocalDate;

/**
 * 回测并发/日配额持久化边界。
 *
 * <p>配额以「所有者 + UTC 日期」维度计数：并发用租约（lease，状态 HELD/RELEASED）表示，
 * 每日次数用计数行表示。reserve/release 必须幂等：同一 runId 重复 reserve 返回既有租约，
 * release 只允许命中一次 HELD 行。</p>
 */
public interface BacktestQuotaRepository {
    /**
     * 为 runId 占用一个并发租约并递增当日计数。
     *
     * @param maxConcurrent 并发上限；null 表示不限
     * @param maxDaily      每日上限；null 表示不限
     * @param usageDate     计数所属日期（调用方按 UTC 取值）
     * @throws EntitlementQuotaExceededException 超出并发或每日上限
     */
    BacktestQuotaReservation reserve(String ownerId, String runId, Long maxConcurrent,
                                     Long maxDaily, LocalDate usageDate);

    /** 释放 runId 的 HELD 租约；返回是否真正发生了状态变更（重复释放返回 false）。 */
    boolean release(String ownerId, String runId);

    /** 查询某日用量快照。 */
    BacktestQuotaUsage usage(String ownerId, LocalDate usageDate);
}
