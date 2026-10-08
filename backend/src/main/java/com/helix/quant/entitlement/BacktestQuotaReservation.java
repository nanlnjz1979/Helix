package com.helix.quant.entitlement;

import java.time.LocalDate;

/**
 * 一次配额占用的结果快照。
 *
 * @param maxConcurrent  并发上限；null 表示不限
 * @param maxDaily       每日上限；null 表示不限
 * @param concurrentUsed 占用后的当前并发数（含本次）
 * @param dailyUsed      占用后的当日计数（含本次）
 */
public record BacktestQuotaReservation(
        String runId,
        LocalDate usageDate,
        Integer maxConcurrent,
        Integer maxDaily,
        int concurrentUsed,
        int dailyUsed) {
}
