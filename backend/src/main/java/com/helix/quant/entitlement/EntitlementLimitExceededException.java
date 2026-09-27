package com.helix.quant.entitlement;

public class EntitlementLimitExceededException extends RuntimeException {
    private final String limitName;
    private final long limitValue;

    public EntitlementLimitExceededException(String limitName, long limitValue) {
        super("当前回测超出账号资源额度");
        this.limitName = limitName;
        this.limitValue = limitValue;
    }

    public String limitName() {
        return limitName;
    }

    public long limitValue() {
        return limitValue;
    }
}
