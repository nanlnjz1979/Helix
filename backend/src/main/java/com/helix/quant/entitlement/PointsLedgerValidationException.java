package com.helix.quant.entitlement;

/** 积分流水查询参数非法（如 pageSize 越界、cursor 不合法）时抛出，映射为 400。 */
public class PointsLedgerValidationException extends RuntimeException {
    public PointsLedgerValidationException(String message) {
        super(message);
    }
}
