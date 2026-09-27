package com.helix.quant.admin;

public class AdminEntitlementQualityUnavailableException extends RuntimeException {
    public AdminEntitlementQualityUnavailableException(Throwable cause) {
        super("授权质量数据暂时不可用", cause);
    }
}
