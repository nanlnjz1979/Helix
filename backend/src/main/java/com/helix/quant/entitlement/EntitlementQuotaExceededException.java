package com.helix.quant.entitlement;

/**
 * 回测配额（并发数或当日次数）超限时抛出。
 *
 * <p>提示文案按 {@code limitName} 是否包含 "Concurrent" 区分并发/每日两种口径。</p>
 */
public class EntitlementQuotaExceededException extends RuntimeException {
    // 超限的额度项名称、上限值与当前已用值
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
