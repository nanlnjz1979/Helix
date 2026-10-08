package com.helix.quant.entitlement;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * 一次积分结算/退款的终态记录。
 *
 * @param status           终态：{@code SETTLED}（已结算）或 {@code REFUNDED}（已退款）
 * @param quotedPoints     报价积分
 * @param actualPoints     实际消耗积分（退款时为 0）
 * @param releasedPoints   结算时退回的未用积分
 * @param refundedPoints   退款时退回的积分
 * @param availableBalance 结算后可用余额（仅在部分查询中带出，否则为 null）
 * @param heldBalance      结算后冻结余额（仅在部分查询中带出，否则为 null）
 */
public record PointsSettlement(
        String runId,
        String accountId,
        String status,
        BigDecimal quotedPoints,
        BigDecimal actualPoints,
        BigDecimal releasedPoints,
        BigDecimal refundedPoints,
        String reason,
        String idempotencyKey,
        BigDecimal availableBalance,
        BigDecimal heldBalance,
        OffsetDateTime createdAt) {
}
