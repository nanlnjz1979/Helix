package com.helix.quant.entitlement;

import java.math.BigDecimal;

/** 积分余额不足以完成冻结/结算时抛出，携带所需与可用积分。 */
public class PointsInsufficientException extends RuntimeException {
    // 所需积分与当前可用积分
    private final BigDecimal required;
    private final BigDecimal available;

    public PointsInsufficientException(BigDecimal required, BigDecimal available) {
        super("积分余额不足");
        this.required = required;
        this.available = available;
    }

    public BigDecimal required() { return required; }

    public BigDecimal available() { return available; }
}
