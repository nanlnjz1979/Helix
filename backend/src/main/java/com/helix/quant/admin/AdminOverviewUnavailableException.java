package com.helix.quant.admin;

/** 运营总览数据加载失败（底层数据访问异常），映射为 HTTP 500。 */
public class AdminOverviewUnavailableException extends RuntimeException {
    public AdminOverviewUnavailableException(Throwable cause) {
        super("运营总览暂时不可用", cause);
    }
}
