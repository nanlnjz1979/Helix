package com.helix.quant.entitlement;

/** 回测请求超出账号资源额度（如区间天数上限）时抛出，携带超限项名称与上限值。 */
public class EntitlementLimitExceededException extends RuntimeException {
    // 被突破的额度项名称（如 maxDateRangeDays）与其上限值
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
