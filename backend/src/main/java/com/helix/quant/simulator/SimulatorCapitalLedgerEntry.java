package com.helix.quant.simulator;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * 资金流水：记录一次划拨（ALLOCATE）或结算（SETTLE），用于对账与审计。
 *
 * @param id 流水 ID
 * @param userId 账户归属用户
 * @param sessionId 关联的模拟会话
 * @param entryType 流水类型：{@code ALLOCATE} 划拨出、{@code SETTLE} 结算回
 * @param amount 本次金额：划拨为划出额，结算为归还的当前市值
 * @param cashBalanceAfter 记账后的未划拨余额
 * @param note 备注
 * @param createdAt 记账时间
 */
public record SimulatorCapitalLedgerEntry(
        String id,
        String userId,
        String sessionId,
        String entryType,
        BigDecimal amount,
        BigDecimal cashBalanceAfter,
        String note,
        OffsetDateTime createdAt) {
}
