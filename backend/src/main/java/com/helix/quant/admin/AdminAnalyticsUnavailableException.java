package com.helix.quant.admin;

/** 数据分析聚合加载失败（底层数据访问异常），映射为 HTTP 500。 */
public class AdminAnalyticsUnavailableException extends RuntimeException {
    public AdminAnalyticsUnavailableException(Throwable cause) {
        super("数据分析暂时不可用", cause);
    }
}
