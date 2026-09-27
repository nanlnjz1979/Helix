package com.helix.quant.admin;

public class AdminLifecycleOverviewUnavailableException extends RuntimeException {
    public AdminLifecycleOverviewUnavailableException(Throwable cause) {
        super("生命周期状态投影暂时不可用", cause);
    }
}
