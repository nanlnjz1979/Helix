package com.helix.quant.entitlement;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * 一次管理员批量积分调整的结果。
 *
 * @param itemCount   调整条目数
 * @param grantTotal  发放合计（正数）
 * @param deductTotal 扣减合计（取绝对值）
 * @param replayed    是否由幂等键命中回放（true 表示本次未新建批次）
 */
public record PointsAdminAdjustmentBatch(
        String id,
        String actorId,
        String idempotencyKey,
        String reason,
        int itemCount,
        BigDecimal grantTotal,
        BigDecimal deductTotal,
        OffsetDateTime createdAt,
        boolean replayed) {

    /** 返回同一批次但标记为幂等回放，供重复请求的响应使用。 */
    public PointsAdminAdjustmentBatch asReplay() {
        return new PointsAdminAdjustmentBatch(id, actorId, idempotencyKey, reason, itemCount,
                grantTotal, deductTotal, createdAt, true);
    }
}
