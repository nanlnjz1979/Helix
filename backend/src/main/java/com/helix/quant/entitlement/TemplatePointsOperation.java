package com.helix.quant.entitlement;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * 一次模板积分操作的结果。
 *
 * @param status        操作状态：HOLD/SETTLE/REFUND/TRANSFERRED/SELF_CLONE
 * @param amount        本次操作金额
 * @param payerBalance  操作后付款方可用余额（发布费类操作与自克隆为 null）
 * @param authorBalance 操作后作者可用余额（发布费类操作与自克隆为 null）
 */
public record TemplatePointsOperation(
        String id,
        String templateVersionId,
        String status,
        BigDecimal amount,
        String idempotencyKey,
        BigDecimal payerBalance,
        BigDecimal authorBalance,
        OffsetDateTime createdAt) {
}
