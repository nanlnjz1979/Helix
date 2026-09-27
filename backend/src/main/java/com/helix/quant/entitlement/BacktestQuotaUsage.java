package com.helix.quant.entitlement;

import java.time.LocalDate;

public record BacktestQuotaUsage(String ownerId, LocalDate usageDate, int concurrentUsed, int dailyUsed) {
}
