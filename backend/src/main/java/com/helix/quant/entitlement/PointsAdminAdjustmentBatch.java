package com.helix.quant.entitlement;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 一次管理员批量积分调整的结果。
 *
 * @param itemCount   调整条目数
 * @param grantTotal  发放合计（正数）
 * @param deductTotal 扣减合计（取绝对值）
 * @param replayed    是否由幂等键命中回放（true 表示本次未新建批次）
 * @param items       逐条结果（用户、变化量、调整后可用余额）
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
        boolean replayed,
        List<Item> items) {

    public PointsAdminAdjustmentBatch {
        items = items == null ? List.of() : List.copyOf(items);
    }

    /**
     * 一条调整结果。
     *
     * @param userId       被调整的用户
     * @param delta        本次变化量
     * @param balanceAfter 调整后的可用余额
     */
    public record Item(String userId, BigDecimal delta, BigDecimal balanceAfter) {
    }

    /**
     * 返回同一批次但标记为幂等回放，供重复请求的响应使用。
     *
     * <p>逐条结果不落批次表，而是按幂等键从积分流水里反查，所以回放时同样能拿到，
     * 不需要在这里另做处理。</p>
     */
    public PointsAdminAdjustmentBatch asReplay() {
        return new PointsAdminAdjustmentBatch(id, actorId, idempotencyKey, reason, itemCount,
                grantTotal, deductTotal, createdAt, true, items);
    }
}
