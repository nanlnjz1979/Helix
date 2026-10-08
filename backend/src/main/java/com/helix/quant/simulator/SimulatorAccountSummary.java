package com.helix.quant.simulator;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 模拟账户（会话）在账户列表中的摘要视图。
 *
 * @param asofDate 已推进到的最新交易日
 * @param cash 当前现金；组合状态缺失时回退为 {@code initialCapital}
 * @param portfolioStateVersion 组合状态乐观锁版本
 */
public record SimulatorAccountSummary(
        String id,
        String status,
        String sourceBacktestRunId,
        LocalDate startDate,
        LocalDate asofDate,
        BigDecimal initialCapital,
        BigDecimal cash,
        long portfolioStateVersion,
        OffsetDateTime updatedAt) {
}
