package com.helix.quant.entitlement;

public class EntitlementQuotaExceededException extends RuntimeException {
    private final String limitName;
    private final long limitValue;
    private final long usedValue;

    public EntitlementQuotaExceededException(String limitName, long limitValue, long usedValue) {
        super(limitName.contains("Concurrent") ? "当前回测并发数已达上限" : "今日回测次数已达上限");
        this.limitName = limitName;
        this.limitValue = limitValue;
        this.usedValue = usedValue;
    }

    public String limitName() { return limitName; }

    public long limitValue() { return limitValue; }

    public long usedValue() { return usedValue; }
}
