package com.helix.quant.entitlement;

import java.time.LocalDate;

/** 某用户某 UTC 日期的回测配额用量快照。 */
public record BacktestQuotaUsage(String ownerId, LocalDate usageDate, int concurrentUsed, int dailyUsed) {
}
