package com.helix.quant.entitlement;

/** 管理员积分调整校验失败（如账户不存在、余额不足、条目非法）时抛出，映射为 422。 */
public class PointsAdminAdjustmentException extends RuntimeException {
    public PointsAdminAdjustmentException(String message) {
        super(message);
    }
}
