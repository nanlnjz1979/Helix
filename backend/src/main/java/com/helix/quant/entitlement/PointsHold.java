package com.helix.quant.entitlement;

import java.math.BigDecimal;

/**
 * 一次积分冻结的结果。
 *
 * @param accountId        账户 ID；无账户时的零金额冻结为 null
 * @param runId            关联的回测任务
 * @param amount           冻结金额
 * @param availableBalance 冻结后的可用余额
 * @param heldBalance      冻结后的冻结余额
 * @param idempotencyKey   本次冻结的幂等键
 */
public record PointsHold(
        String accountId,
        String runId,
        BigDecimal amount,
        BigDecimal availableBalance,
        BigDecimal heldBalance,
        String idempotencyKey) {
}
