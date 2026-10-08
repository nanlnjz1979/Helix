package com.helix.quant.entitlement;

import java.math.BigDecimal;

/**
 * 单条积分调整。
 *
 * @param userId 被调整用户
 * @param delta  积分变化量：正数发放、负数扣减（单位：积分）
 */
public record PointsAdminAdjustmentItem(String userId, BigDecimal delta) {
}
