package com.helix.quant.entitlement;

import java.math.BigDecimal;

public class PointsInsufficientException extends RuntimeException {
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
