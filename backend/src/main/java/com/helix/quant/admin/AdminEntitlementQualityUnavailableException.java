package com.helix.quant.admin;

/** 授权质量数据加载失败（底层数据访问异常），映射为 HTTP 500。 */
public class AdminEntitlementQualityUnavailableException extends RuntimeException {
    public AdminEntitlementQualityUnavailableException(Throwable cause) {
        super("授权质量数据暂时不可用", cause);
    }
}
