package com.helix.quant.admin;

/** 生命周期状态投影加载失败（底层数据访问异常），映射为 HTTP 500。 */
public class AdminLifecycleOverviewUnavailableException extends RuntimeException {
    public AdminLifecycleOverviewUnavailableException(Throwable cause) {
        super("生命周期状态投影暂时不可用", cause);
    }
}
