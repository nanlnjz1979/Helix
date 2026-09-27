package com.helix.quant.admin;

public class AdminOverviewUnavailableException extends RuntimeException {
    public AdminOverviewUnavailableException(Throwable cause) {
        super("运营总览暂时不可用", cause);
    }
}
